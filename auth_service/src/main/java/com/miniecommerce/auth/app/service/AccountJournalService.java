package com.miniecommerce.auth.app.service;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.miniecommerce.auth.app.port.outbound.persistence.LedgerTransactionPort;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class AccountJournalService {
    private final LedgerTransactionPort ledgerTransactions;

    public AccountJournalService(LedgerTransactionPort ledgerTransactions) {
        this.ledgerTransactions = ledgerTransactions;
    }

    public void recordTransferEntries(
            UUID transactionId, AccountCommand command, long sourceAfter, long settlementAfter) {
        // Both legs use equal amounts, one journal ID and the caller's balance transaction.
        ledgerTransactions.recordEntry(transactionId, command.sourceAccount(), "DEBIT", command.amount(),
                command.currency(), sourceAfter, "TRANSFER", command.operationKey(), command.referenceId());
        ledgerTransactions.recordEntry(transactionId, command.settlementAccount(), "CREDIT", command.amount(),
                command.currency(), settlementAfter, "TRANSFER", command.operationKey(), command.referenceId());
    }

    // Preserve existing single-account IMPORT journal semantics for opening balances.
    public void recordOpeningBalanceEntry(Long accountId, long balance, String currency) {
        ledgerTransactions.recordEntry(UUID.randomUUID(), accountId, "CREDIT", balance, currency, balance,
                "IMPORT", "IMPORT:" + accountId, accountId.toString());
    }
}
