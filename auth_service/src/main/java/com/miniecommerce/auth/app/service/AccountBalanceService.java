package com.miniecommerce.auth.app.service;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountReply;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountBalanceService {
  private final JdbcTemplate db;
  private final AccountJournalService journal;
  private final ObjectMapper mapper;

  public AccountBalanceService(
      JdbcTemplate db, ObjectMapper mapper, AccountJournalService journal) {
    this.db = db;
    this.journal = journal;
    this.mapper = mapper;
  }

  @Transactional
  @FlowStep(
      flow = "place-order",
      id = "auth.balance-command")
  public AccountReply executeBalanceCommand(AccountCommand command) {
    command.validate();
    int inserted =
        db.update(
            """
            INSERT INTO account_inbox (message_id,operation_key,fingerprint) VALUES (?,?,?)
            ON CONFLICT DO NOTHING
            """,
            command.messageId(),
            command.operationKey(),
            command.fingerprint());
    if (inserted == 0) {
      var fingerprints =
          db.queryForList(
              """
              SELECT fingerprint FROM account_inbox WHERE message_id=? OR operation_key=?
              """,
              String.class,
              command.messageId(),
              command.operationKey());
      if (fingerprints.isEmpty()
          || fingerprints.stream().anyMatch(value -> !value.equals(command.fingerprint())))
        throw new IllegalArgumentException("Account command idempotency conflict");
      String response =
          db.queryForObject(
              "SELECT response FROM account_inbox WHERE operation_key=?",
              String.class,
              command.operationKey());
      try {
        return mapper.readValue(response, AccountReply.class);
      } catch (JsonProcessingException error) {
        throw new IllegalStateException("Invalid stored account reply", error);
      }
    }
    if ("HOLD".equals(command.action())) {
      db.update(
          """
INSERT INTO ledger_hold (id,reference_id,account_id,settlement_account,amount,currency,status)
VALUES (?,?,?,?,?,?,'HOLD_PENDING') ON CONFLICT DO NOTHING
""",
          command.holdId(),
          command.referenceId(),
          command.sourceAccount(),
          command.settlementAccount(),
          command.amount(),
          command.currency());
    }
    var holds =
        db.query(
            "SELECT * FROM ledger_hold WHERE id=? FOR UPDATE",
            (r, n) ->
                new Hold(
                    r.getString("reference_id"), r.getObject("account_id", UUID.class),
                    r.getObject("settlement_account", UUID.class), r.getLong("amount"),
                    r.getString("currency"), r.getString("status")),
            command.holdId());
    if (holds.isEmpty())
      return storeCommandResult(command, false, "HOLD_NOT_FOUND", null, null, null);
    Hold hold = holds.getFirst();
    if (!hold.matches(command))
      return storeCommandResult(command, false, "HOLD_PAYLOAD_CONFLICT", null, null, null);
    String expected = "HOLD".equals(command.action()) ? "HOLD_PENDING" : "HELD";
    if (!expected.equals(hold.status()))
      return storeCommandResult(command, false, "HOLD_STATE_CONFLICT", null, null, null);

    // Lock hold first, then both balances in account-ID order. These locks, balance updates,
    // the debit/credit pair and the retry response all belong to this local DB transaction.
    Map<UUID, Balance> balances =
        db
            .query(
                """
                SELECT account_id,currency,balance,held_amount FROM account_balance
                WHERE account_id IN (?,?) ORDER BY account_id FOR UPDATE
                """,
                (r, n) ->
                    new Balance(
                        r.getObject("account_id", UUID.class),
                        r.getString("currency").trim(),
                        r.getLong("balance"),
                        r.getLong("held_amount")),
                command.sourceAccount(),
                command.settlementAccount())
            .stream()
            .collect(Collectors.toMap(Balance::id, Function.identity()));
    Balance source = balances.get(command.sourceAccount());
    Balance settlement = balances.get(command.settlementAccount());
    boolean release = "RELEASE".equals(command.action());
    if (source == null
        || !source.currency().equals(command.currency())
        || (!release
            && (settlement == null || !settlement.currency().equals(command.currency())))) {
      return rejectBalanceCommand(command, "ACCOUNT_OR_CURRENCY_INVALID");
    }
    if ("HOLD".equals(command.action()) && source.balance() - source.held() < command.amount()) {
      return rejectBalanceCommand(command, "INSUFFICIENT_FUNDS");
    }
    if (!"HOLD".equals(command.action()) && source.held() < command.amount()) {
      return rejectBalanceCommand(command, "HELD_BALANCE_MISMATCH");
    }
    long sourceAfter = source.balance();
    Long settlementAfter = settlement == null ? null : settlement.balance();
    UUID transactionId = null;
    String status;
    switch (command.action()) {
      case "HOLD" -> {
        db.update(
            """
            UPDATE account_balance SET held_amount=held_amount+?,version=version+1,
            updated_at=CURRENT_TIMESTAMP WHERE account_id=?
            """,
            command.amount(),
            command.sourceAccount());
        status = "HELD";
      }
      case "POST" -> {
        try {
          settlementAfter = Math.addExact(settlement.balance(), command.amount());
        } catch (ArithmeticException overflow) {
          return rejectBalanceCommand(command, "BALANCE_OVERFLOW");
        }
        sourceAfter = Math.subtractExact(source.balance(), command.amount());
        db.update(
            """
            UPDATE account_balance SET balance=?,held_amount=held_amount-?,version=version+1,
            updated_at=CURRENT_TIMESTAMP WHERE account_id=?
            """,
            sourceAfter,
            command.amount(),
            command.sourceAccount());
        db.update(
            """
UPDATE account_balance SET balance=?,version=version+1,updated_at=CURRENT_TIMESTAMP WHERE account_id=?
""",
            settlementAfter,
            command.settlementAccount());
        transactionId = UUID.randomUUID();
        journal.recordTransferEntries(transactionId, command, sourceAfter, settlementAfter);
        status = "POSTED";
      }
      case "RELEASE" -> {
        db.update(
            """
            UPDATE account_balance SET held_amount=held_amount-?,version=version+1,
            updated_at=CURRENT_TIMESTAMP WHERE account_id=?
            """,
            command.amount(),
            command.sourceAccount());
        status = "RELEASED";
      }
      default -> throw new IllegalArgumentException("Unsupported account action");
    }
    db.update(
        "UPDATE ledger_hold SET status=?,ledger_txn_id=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
        status,
        transactionId,
        command.holdId());
    recordBalanceOperation(command, true);
    return storeCommandResult(
        command,
        true,
        null,
        sourceAfter,
        settlementAfter,
        transactionId == null ? null : transactionId.toString());
  }

  private AccountReply rejectBalanceCommand(AccountCommand command, String reason) {
    String status = "HOLD".equals(command.action()) ? "REJECTED" : command.action() + "_REJECTED";
    db.update(
        "UPDATE ledger_hold SET status=?,failure_code=?,updated_at=CURRENT_TIMESTAMP WHERE id=?",
        status,
        reason,
        command.holdId());
    recordBalanceOperation(command, false);
    return storeCommandResult(command, false, reason, null, null, null);
  }

  private void recordBalanceOperation(AccountCommand command, boolean success) {
    db.update(
        """
INSERT INTO ledger_operation (operation_key,hold_id,message_id,action,status) VALUES (?,?,?,?,?)
""",
        command.operationKey(),
        command.holdId(),
        command.messageId(),
        command.action(),
        success ? "SUCCEEDED" : "REJECTED");
  }

  private AccountReply storeCommandResult(
      AccountCommand command,
      boolean success,
      String reason,
      Long source,
      Long settlement,
      String transactionId) {
    String id = UUID.randomUUID().toString();
    AccountReply reply =
        new AccountReply(
            id,
            command.messageId(),
            command.operationKey(),
            command.holdId(),
            command.action(),
            success,
            reason,
            source,
            settlement,
            1,
            command,
            transactionId);
    try {
      db.update(
          "UPDATE account_inbox SET response=? WHERE operation_key=?",
          mapper.writeValueAsString(reply),
          command.operationKey());
    } catch (JsonProcessingException error) {
      throw new IllegalStateException("Cannot store account reply", error);
    }
    return reply;
  }

  private record Balance(UUID id, String currency, long balance, long held) {}

  private record Hold(
      String reference, UUID source, UUID settlement, long amount, String currency, String status) {
    boolean matches(AccountCommand c) {
      return reference.equals(c.referenceId())
          && source.equals(c.sourceAccount())
          && settlement.equals(c.settlementAccount())
          && amount == c.amount()
          && currency.equals(c.currency());
    }
  }
}
