package com.miniecommerce.auth.app.service;

import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class AccountJournalService {
  private final JdbcTemplate db;

  public AccountJournalService(JdbcTemplate db) {
    this.db = db;
  }

  public void recordTransferEntries(
      UUID transactionId, AccountCommand command, long sourceAfter, long settlementAfter) {
    // Both legs use equal amounts, one journal ID and the caller's balance transaction.
    db.update(
        """
INSERT INTO ledger_transaction
    (transaction_id,account_id,direction,amount,currency,balance_after,type,idempotency_key,reference_id)
VALUES (?,?,'DEBIT',?,?,?,'TRANSFER',?,?), (?,?,'CREDIT',?,?,?,'TRANSFER',?,?)
""",
        transactionId,
        command.sourceAccount(),
        command.amount(),
        command.currency(),
        sourceAfter,
        command.operationKey(),
        command.referenceId(),
        transactionId,
        command.settlementAccount(),
        command.amount(),
        command.currency(),
        settlementAfter,
        command.operationKey(),
        command.referenceId());
  }

  // Preserve existing single-account IMPORT journal semantics for opening balances.
  public void recordOpeningBalanceEntry(UUID accountId, long balance, String currency) {
    db.update(
        """
INSERT INTO ledger_transaction
    (transaction_id,account_id,direction,amount,currency,balance_after,type,idempotency_key,reference_id)
VALUES (?,?,'CREDIT',?,?,?,'IMPORT',?,?)
""",
        UUID.randomUUID(),
        accountId,
        balance,
        currency,
        balance,
        "IMPORT:" + accountId,
        accountId.toString());
  }
}
