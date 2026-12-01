package com.miniecommerce.ledger.app.service;

import com.miniecommerce.common.payment.*;
import com.miniecommerce.ledger.domain.LedgerHold;
import com.miniecommerce.ledger.adapter.outbound.messaging.LedgerOutbox;
import com.miniecommerce.ledger.adapter.outbound.persistence.LedgerInbox;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import java.util.UUID;

@Service
public class LedgerService {
    private final DatabaseClient db;
    private final TransactionalOperator tx;
    private final LedgerOutbox outbox;
    private final LedgerInbox inbox;
    private final String settlementAccount;
    private final String commandsTopic;

    public LedgerService(DatabaseClient db, TransactionalOperator tx, LedgerOutbox outbox, LedgerInbox inbox,
            @Value("${app.ledger.settlement-account}") String settlementAccount,
            @Value("${app.kafka.topics.account-commands}") String commandsTopic) {
        this.db = db; this.tx = tx; this.outbox = outbox; this.inbox = inbox;
        this.settlementAccount = settlementAccount; this.commandsTopic = commandsTopic;
    }

    public Mono<LedgerReply> hold(String key, PaymentCommand command) {
        return Mono.defer(() -> {
            requireKey(command.orderId() + ":hold", key);
            // Existing requests must remain readable even if deployment configuration changes.
            return db.sql("SELECT * FROM ledger_hold WHERE reference_id=:ref FOR UPDATE")
                    .bind("ref", command.orderId()).map(this::mapHold).one()
                    .switchIfEmpty(Mono.defer(() -> createHold(command)))
                    .flatMap(hold -> {
                        if (!hold.source().equals(command.sourceAccount()) || hold.amount() != command.amount()
                                || !hold.currency().equals(command.currency()))
                            return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency payload conflict"));
                        return enqueue(hold, "HOLD").then(find(hold.id()));
                    });
        }).as(tx::transactional);
    }

    private Mono<LedgerHold> createHold(PaymentCommand command) {
        if (settlementAccount.isBlank()) return Mono.error(new ResponseStatusException(
                HttpStatus.SERVICE_UNAVAILABLE, "Ledger settlement account is not configured"));
        UUID settlement = UUID.fromString(settlementAccount);
        if (settlement.equals(command.sourceAccount())) return Mono.error(new ResponseStatusException(
                HttpStatus.UNPROCESSABLE_ENTITY, "Source and settlement must differ"));
        return db.sql("""
                INSERT INTO ledger_hold (id,reference_id,account_id,settlement_account,amount,currency,status)
                VALUES (:id,:ref,:source,:settlement,:amount,:currency,'HOLD_PENDING') ON CONFLICT (reference_id) DO NOTHING
                """).bind("id", UUID.randomUUID().toString()).bind("ref", command.orderId())
                .bind("source", command.sourceAccount()).bind("settlement", settlement)
                .bind("amount", command.amount()).bind("currency", command.currency()).fetch().rowsUpdated()
                .then(db.sql("SELECT * FROM ledger_hold WHERE reference_id=:ref FOR UPDATE")
                        .bind("ref", command.orderId()).map(this::mapHold).one());
    }

    public Mono<LedgerReply> finish(String id, String key, String action) {
        return Mono.defer(() -> lockedHold(id).flatMap(hold -> {
            if (!java.util.Set.of("POST", "RELEASE").contains(action))
                return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported action"));
            requireKey(hold.reference() + ":" + action.toLowerCase(java.util.Locale.ROOT), key);
            String target = "POST".equals(action) ? "POSTED" : "RELEASED";
            if (target.equals(hold.status()) || (action + "_PENDING").equals(hold.status())
                    || (action + "_REJECTED").equals(hold.status())) return Mono.just(hold.reply());
            if (!"HELD".equals(hold.status())) return Mono.error(new ResponseStatusException(
                    HttpStatus.CONFLICT, "Hold cannot " + action + " from " + hold.status()));
            return db.sql("UPDATE ledger_hold SET status=:status,updated_at=CURRENT_TIMESTAMP WHERE id=:id")
                    .bind("status", action + "_PENDING").bind("id", id).fetch().rowsUpdated()
                    .then(enqueue(hold, action)).then(find(id));
        })).as(tx::transactional);
    }

    public Mono<LedgerReply> find(String id) {
        return db.sql("SELECT * FROM ledger_hold WHERE id=:id").bind("id", id).map(this::mapHold).one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Hold not found")))
                .map(LedgerHold::reply);
    }

    private Mono<Void> enqueue(LedgerHold hold, String action) {
        String key = hold.reference() + ":" + action.toLowerCase(java.util.Locale.ROOT);
        String messageId = UUID.randomUUID().toString();
        AccountCommand command = new AccountCommand(messageId, key, hold.id(), hold.reference(), action,
                hold.source(), hold.settlement(), hold.amount(), hold.currency(), 1);
        command.validate();
        return db.sql("""
                INSERT INTO ledger_operation (operation_key,hold_id,message_id,action) VALUES (:key,:hold,:message,:action)
                ON CONFLICT (operation_key) DO NOTHING
                """).bind("key", key).bind("hold", hold.id()).bind("message", messageId).bind("action", action)
                .fetch().rowsUpdated().flatMap(inserted -> inserted == 0 ? Mono.empty()
                        : outbox.append(messageId, hold.id(), commandsTopic, command));
    }

    public Mono<Void> onReply(AccountReply reply) {
        return Mono.defer(() -> {
            if (reply.schemaVersion() != 1 || reply.messageId() == null || reply.commandId() == null
                    || reply.operationKey() == null || reply.holdId() == null
                    || !java.util.Set.of("HOLD", "POST", "RELEASE").contains(reply.action() == null ? "" : reply.action())
                    || (!reply.succeeded() && (reply.failureCode() == null || reply.failureCode().isBlank())))
                return Mono.error(new IllegalArgumentException("Invalid account reply"));
            String fingerprint = reply.commandId() + "|" + reply.operationKey() + "|" + reply.holdId() + "|"
                    + reply.action() + "|" + reply.succeeded() + "|" + reply.failureCode() + "|"
                    + reply.sourceBalance() + "|" + reply.settlementBalance();
            return inbox.consume(reply.messageId(), reply.operationKey(), fingerprint, () -> applyReply(reply));
        }).as(tx::transactional);
    }

    private Mono<Void> applyReply(AccountReply reply) {
        return lockedHold(reply.holdId()).flatMap(hold -> db.sql("""
                SELECT message_id,action,status FROM ledger_operation WHERE operation_key=:key AND hold_id=:hold
                """).bind("key", reply.operationKey()).bind("hold", hold.id())
                .map((r, m) -> new Operation(r.get("message_id", String.class), r.get("action", String.class), r.get("status", String.class)))
                .one().switchIfEmpty(Mono.error(new IllegalArgumentException("Unknown ledger operation")))
                .flatMap(operation -> {
                    if (!operation.messageId().equals(reply.commandId()) || !operation.action().equals(reply.action())
                            || !"PENDING".equals(operation.status()) || !(reply.action() + "_PENDING").equals(hold.status()))
                        return Mono.error(new IllegalArgumentException("Account reply does not match pending operation"));
                    UUID transactionId = reply.succeeded() && "POST".equals(reply.action()) ? UUID.randomUUID() : null;
                    String state = reply.succeeded() ? switch (reply.action()) {
                        case "HOLD" -> "HELD";
                        case "POST" -> "POSTED";
                        default -> "RELEASED";
                    } : "HOLD".equals(reply.action()) ? "REJECTED" : reply.action() + "_REJECTED";
                    Mono<Void> journal = Mono.empty();
                    if (transactionId != null) {
                        if (reply.sourceBalance() == null || reply.settlementBalance() == null)
                            return Mono.error(new IllegalArgumentException("Posted result must include both balances"));
                        journal = entry(transactionId, hold.source(), "DEBIT", hold.amount(), hold.currency(),
                                reply.sourceBalance(), "TRANSFER", reply.operationKey(), hold.reference())
                                .then(entry(transactionId, hold.settlement(), "CREDIT", hold.amount(), hold.currency(),
                                        reply.settlementBalance(), "TRANSFER", reply.operationKey(), hold.reference()));
                    }
                    DatabaseClient.GenericExecuteSpec update = db.sql("""
                            UPDATE ledger_hold SET status=:status,ledger_txn_id=:txn,failure_code=:failure,
                            updated_at=CURRENT_TIMESTAMP WHERE id=:id
                            """).bind("id", hold.id()).bind("status", state);
                    update = transactionId == null ? update.bindNull("txn", UUID.class) : update.bind("txn", transactionId);
                    update = reply.failureCode() == null ? update.bindNull("failure", String.class) : update.bind("failure", reply.failureCode());
                    return journal.then(update.fetch().rowsUpdated())
                            .then(db.sql("UPDATE ledger_operation SET status=:status,updated_at=CURRENT_TIMESTAMP WHERE operation_key=:key")
                                    .bind("key", reply.operationKey()).bind("status", reply.succeeded() ? "SUCCEEDED" : "REJECTED")
                                    .fetch().rowsUpdated()).then();
                }));
    }

    public Mono<Void> onOpeningBalance(AccountBalanceOpened event) {
        return Mono.defer(() -> {
            if (event.schemaVersion() != 1 || event.messageId() == null || event.accountId() == null
                    || event.balance() <= 0 || event.currency() == null || !event.currency().matches("[A-Z]{3}"))
                return Mono.error(new IllegalArgumentException("Invalid opening balance event"));
            String key = "IMPORT:" + event.accountId();
            return inbox.consume(event.messageId(), key, event.accountId() + "|" + event.balance() + "|" + event.currency(),
                    () -> entry(UUID.randomUUID(), event.accountId(), "CREDIT", event.balance(), event.currency(),
                            event.balance(), "IMPORT", key, event.accountId().toString()));
        }).as(tx::transactional);
    }

    private Mono<Void> entry(UUID txn, UUID account, String direction, long amount, String currency,
            long balance, String type, String key, String reference) {
        return db.sql("""
                INSERT INTO ledger_transaction (transaction_id,account_id,direction,amount,currency,balance_after,type,idempotency_key,reference_id)
                VALUES (:txn,:account,:direction,:amount,:currency,:balance,:type,:key,:reference)
                """).bind("txn", txn).bind("account", account).bind("direction", direction).bind("amount", amount)
                .bind("currency", currency).bind("balance", balance).bind("type", type).bind("key", key)
                .bind("reference", reference).fetch().rowsUpdated().then();
    }

    private Mono<LedgerHold> lockedHold(String id) {
        return db.sql("SELECT * FROM ledger_hold WHERE id=:id FOR UPDATE").bind("id", id).map(this::mapHold).one()
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND, "Hold not found")));
    }
    private LedgerHold mapHold(io.r2dbc.spi.Row row, io.r2dbc.spi.RowMetadata metadata) {
        return new LedgerHold(row.get("id", String.class), row.get("reference_id", String.class),
                row.get("account_id", UUID.class), row.get("settlement_account", UUID.class), row.get("amount", Long.class),
                row.get("currency", String.class), row.get("status", String.class), row.get("ledger_txn_id", UUID.class));
    }
    private void requireKey(String expected, String actual) {
        if (!expected.equals(actual)) throw new ResponseStatusException(HttpStatus.CONFLICT, "Invalid idempotency key");
    }
    private record Operation(String messageId, String action, String status) {}
}
