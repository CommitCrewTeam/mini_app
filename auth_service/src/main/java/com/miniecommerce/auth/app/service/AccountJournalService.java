package com.miniecommerce.auth.app.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.miniecommerce.auth.app.port.outbound.persistence.LedgerTransactionPort;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import com.miniecommerce.auth.domain.LedgerPojo.LedgerTransactionEntry;
import com.miniecommerce.auth.domain.LedgerPojo.LedgerTransfer;
import com.miniecommerce.auth.domain.enums.Direction;

@Service
@Transactional(propagation = Propagation.MANDATORY)
public class AccountJournalService {
    private final LedgerTransactionPort ledgerTransactions;

    public AccountJournalService(LedgerTransactionPort ledgerTransactions) {
        this.ledgerTransactions = ledgerTransactions;
    }

    public void recordTransferEntries(LedgerTransfer transfer) {
        // Both legs use equal amounts, one journal ID and the caller's balance transaction.
        AccountCommand command = transfer.command();
        ledgerTransactions.recordEntries(List.of(
                LedgerTransactionEntry.transfer(
                        transfer.transactionId(), command, command.sourceAccount(), Direction.DEBIT,
                        transfer.sourceBalanceAfter()),
                LedgerTransactionEntry.transfer(
                        transfer.transactionId(), command, command.settlementAccount(), Direction.CREDIT,
                        transfer.settlementBalanceAfter())));
    }
}
