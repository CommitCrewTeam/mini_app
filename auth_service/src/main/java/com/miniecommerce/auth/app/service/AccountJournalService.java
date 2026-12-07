package com.miniecommerce.auth.app.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.miniecommerce.auth.adapter.outbound.persistence.LedgerTransactionEntity;
import com.miniecommerce.auth.adapter.outbound.persistence.LedgerTransactionJpaRepository;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class AccountJournalService {
  private final LedgerTransactionJpaRepository ledgerTransactions;

  public AccountJournalService(LedgerTransactionJpaRepository ledgerTransactions) {
    this.ledgerTransactions = ledgerTransactions;
  }

  public void recordTransferEntries(
      UUID transactionId, AccountCommand command, long sourceAfter, long settlementAfter) {
    // Both legs use equal amounts, one journal ID and the caller's balance transaction.
    ledgerTransactions.save(LedgerTransactionEntity.builder()
        .transactionId(transactionId)
        .accountId(command.sourceAccount())
        .direction("DEBIT")
        .amount(command.amount())
        .currency(command.currency())
        .balanceAfter(sourceAfter)
        .type("TRANSFER")
        .idempotencyKey(command.operationKey())
        .referenceId(command.referenceId())
        .build());
    ledgerTransactions.save(LedgerTransactionEntity.builder()
        .transactionId(transactionId)
        .accountId(command.settlementAccount())
        .direction("CREDIT")
        .amount(command.amount())
        .currency(command.currency())
        .balanceAfter(settlementAfter)
        .type("TRANSFER")
        .idempotencyKey(command.operationKey())
        .referenceId(command.referenceId())
        .build());
  }

  // Preserve existing single-account IMPORT journal semantics for opening balances.
  public void recordOpeningBalanceEntry(UUID accountId, long balance, String currency) {
    ledgerTransactions.save(LedgerTransactionEntity.builder()
        .transactionId(UUID.randomUUID())
        .accountId(accountId)
        .direction("CREDIT")
        .amount(balance)
        .currency(currency)
        .balanceAfter(balance)
        .type("IMPORT")
        .idempotencyKey("IMPORT:" + accountId)
        .referenceId(accountId.toString())
        .build());
  }
}
