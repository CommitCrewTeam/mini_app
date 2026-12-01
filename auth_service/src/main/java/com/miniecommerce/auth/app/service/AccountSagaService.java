package com.miniecommerce.auth.app.service;

import com.miniecommerce.auth.adapter.outbound.messaging.AccountOutbox;
import com.miniecommerce.common.payment.AccountCommand;
import com.miniecommerce.common.payment.AccountReply;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class AccountSagaService {
    private final JdbcTemplate db;
    private final AccountOutbox outbox;
    private final String repliesTopic;

    public AccountSagaService(JdbcTemplate db, AccountOutbox outbox,
            @Value("${app.kafka.topics.account-replies}") String repliesTopic) {
        this.db = db;
        this.outbox = outbox;
        this.repliesTopic = repliesTopic;
    }

    @Transactional
    public void handle(AccountCommand command) {
        command.validate();
        int inserted = db.update("""
                INSERT INTO account_inbox (message_id,operation_key,fingerprint) VALUES (?,?,?)
                ON CONFLICT DO NOTHING
                """, command.messageId(), command.operationKey(), command.fingerprint());
        if (inserted == 0) {
            var fingerprints = db.queryForList("""
                    SELECT fingerprint FROM account_inbox WHERE message_id=? OR operation_key=?
                    """, String.class, command.messageId(), command.operationKey());
            if (fingerprints.isEmpty() || fingerprints.stream().anyMatch(value -> !value.equals(command.fingerprint())))
                throw new IllegalArgumentException("Account command idempotency conflict");
            return; // The original result is durably queued in outbox already.
        }
        if ("HOLD".equals(command.action())) {
            db.update("""
                    INSERT INTO account_hold (id,reference_id,account_id,settlement_account,amount,currency,status)
                    VALUES (?,?,?,?,?,?,'PENDING') ON CONFLICT DO NOTHING
                    """, command.holdId(), command.referenceId(), command.sourceAccount(),
                    command.settlementAccount(), command.amount(), command.currency());
        }
        var holds = db.query("SELECT * FROM account_hold WHERE id=? FOR UPDATE", (r, n) -> new Hold(
                r.getString("reference_id"), r.getObject("account_id", UUID.class),
                r.getObject("settlement_account", UUID.class), r.getLong("amount"),
                r.getString("currency"), r.getString("status")), command.holdId());
        if (holds.isEmpty()) { reject(command, "HOLD_NOT_FOUND"); return; }
        Hold hold = holds.getFirst();
        if (!hold.matches(command)) { reject(command, "HOLD_PAYLOAD_CONFLICT"); return; }
        String expected = "HOLD".equals(command.action()) ? "PENDING" : "HELD";
        if (!expected.equals(hold.status())) { reject(command, "HOLD_STATE_CONFLICT"); return; }

        // The hold and both balances are locked in a deterministic order. Concurrent
        // operations cannot overspend, or post and release the same held amount.
        Map<UUID, Balance> balances = db.query("""
                SELECT account_id,currency,balance,held_amount FROM account_balance
                WHERE account_id IN (?,?) ORDER BY account_id FOR UPDATE
                """, (r, n) -> new Balance(r.getObject("account_id", UUID.class), r.getString("currency").trim(),
                r.getLong("balance"), r.getLong("held_amount")), command.sourceAccount(), command.settlementAccount())
                .stream().collect(Collectors.toMap(Balance::id, Function.identity()));
        Balance source = balances.get(command.sourceAccount());
        Balance settlement = balances.get(command.settlementAccount());
        boolean release = "RELEASE".equals(command.action());
        if (source == null || !source.currency().equals(command.currency())
                || (!release && (settlement == null || !settlement.currency().equals(command.currency())))) {
            reject(command, "ACCOUNT_OR_CURRENCY_INVALID"); return;
        }
        if ("HOLD".equals(command.action()) && source.balance() - source.held() < command.amount()) {
            reject(command, "INSUFFICIENT_FUNDS"); return;
        }
        if (!"HOLD".equals(command.action()) && source.held() < command.amount()) {
            reject(command, "HELD_BALANCE_MISMATCH"); return;
        }
        long sourceAfter = source.balance();
        Long settlementAfter = settlement == null ? null : settlement.balance();
        String status;
        switch (command.action()) {
            case "HOLD" -> {
                db.update("""
                        UPDATE account_balance SET held_amount=held_amount+?,version=version+1,
                        updated_at=CURRENT_TIMESTAMP WHERE account_id=?
                        """, command.amount(), command.sourceAccount());
                status = "HELD";
            }
            case "POST" -> {
                try { settlementAfter = Math.addExact(settlement.balance(), command.amount()); }
                catch (ArithmeticException overflow) { reject(command, "BALANCE_OVERFLOW"); return; }
                sourceAfter = Math.subtractExact(source.balance(), command.amount());
                db.update("""
                        UPDATE account_balance SET balance=?,held_amount=held_amount-?,version=version+1,
                        updated_at=CURRENT_TIMESTAMP WHERE account_id=?
                        """, sourceAfter, command.amount(), command.sourceAccount());
                db.update("""
                        UPDATE account_balance SET balance=?,version=version+1,updated_at=CURRENT_TIMESTAMP WHERE account_id=?
                        """, settlementAfter, command.settlementAccount());
                status = "POSTED";
            }
            case "RELEASE" -> {
                db.update("""
                        UPDATE account_balance SET held_amount=held_amount-?,version=version+1,
                        updated_at=CURRENT_TIMESTAMP WHERE account_id=?
                        """, command.amount(), command.sourceAccount());
                status = "RELEASED";
            }
            default -> throw new IllegalArgumentException("Unsupported account action");
        }
        db.update("UPDATE account_hold SET status=?,updated_at=CURRENT_TIMESTAMP WHERE id=?", status, command.holdId());
        reply(command, true, null, sourceAfter, settlementAfter);
    }

    private void reject(AccountCommand command, String reason) {
        if ("HOLD".equals(command.action())) {
            db.update("UPDATE account_hold SET status='REJECTED',updated_at=CURRENT_TIMESTAMP WHERE id=? AND status='PENDING'",
                    command.holdId());
        }
        reply(command, false, reason, null, null);
    }

    private void reply(AccountCommand command, boolean success, String reason, Long source, Long settlement) {
        String id = UUID.randomUUID().toString();
        outbox.append(id, command.holdId(), repliesTopic, new AccountReply(id, command.messageId(),
                command.operationKey(), command.holdId(), command.action(), success, reason, source, settlement, 1));
    }

    private record Balance(UUID id, String currency, long balance, long held) {}
    private record Hold(String reference, UUID source, UUID settlement, long amount, String currency, String status) {
        boolean matches(AccountCommand command) {
            return reference.equals(command.referenceId()) && source.equals(command.sourceAccount())
                    && settlement.equals(command.settlementAccount()) && amount == command.amount()
                    && currency.equals(command.currency());
        }
    }
}
