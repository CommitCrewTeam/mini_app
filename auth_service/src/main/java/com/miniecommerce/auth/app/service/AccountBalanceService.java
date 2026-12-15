package com.miniecommerce.auth.app.service;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.auth.app.port.outbound.persistence.AccountBalancePort;
import com.miniecommerce.auth.app.port.outbound.persistence.AccountInboxPort;
import com.miniecommerce.auth.app.port.outbound.persistence.LedgerHoldPort;
import com.miniecommerce.auth.app.port.outbound.persistence.LedgerOperationPort;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentReply;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceView;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountReply;
import com.miniecommerce.auth.domain.LedgerPojo.BalanceSnapshot;
import com.miniecommerce.auth.domain.LedgerPojo.HoldSnapshot;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.transaction.profiling.TransactionProfilingSupport;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;

@Service
public class AccountBalanceService {
    private final AccountInboxPort accountInbox;
    private final LedgerHoldPort ledgerHolds;
    private final LedgerOperationPort ledgerOperations;
    private final AccountBalancePort accountBalances;
    private final AccountJournalService journal;
    private final ObjectMapper mapper;
    private final EntityManager entityManager;
    private final int lockHoldSeconds;

    public AccountBalanceService(
            AccountInboxPort accountInbox,
            LedgerHoldPort ledgerHolds,
            LedgerOperationPort ledgerOperations,
            AccountBalancePort accountBalances,
            ObjectMapper mapper,
            AccountJournalService journal,
            EntityManager entityManager,
            @Value("${app.adjustment.lock-hold-seconds:1}") int lockHoldSeconds) {
        this.accountInbox = accountInbox;
        this.ledgerHolds = ledgerHolds;
        this.ledgerOperations = ledgerOperations;
        this.accountBalances = accountBalances;
        this.journal = journal;
        this.mapper = mapper;
        this.entityManager = entityManager;
        this.lockHoldSeconds = lockHoldSeconds;
    }

    @Transactional
    @FlowStep(flow = "place_order", id = "auth.balance_command")
    @KeyTakeWay(type = KeyTakeWayType.SEMANTIC_LOCK,
            message = "HOLD requires HOLD_PENDING; POST/RELEASE require HELD. Checking the hold state under its row lock prevents conflicting settlement after POSTED or RELEASED.")
    public AccountReply executeBalanceCommand(AccountCommand command) {
        command.validate();
        int inserted = accountInbox.insertIfAbsent(command.messageId(), command.operationKey(), command.fingerprint());
        if (inserted == 0) {
            List<String> fingerprints = accountInbox.findFingerprints(command.messageId(), command.operationKey());
            if (fingerprints.isEmpty() || fingerprints.stream().anyMatch(value -> !value.equals(command.fingerprint()))) {
                throw new IllegalArgumentException("Account command idempotency conflict");
            }
            String response = accountInbox.findResponse(command.operationKey()).orElse(null);
            try {
                return mapper.readValue(response, AccountReply.class);
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("Invalid stored account reply", error);
            }
        }

        if ("HOLD".equals(command.action())) {
            ledgerHolds.insertIfAbsent(command.holdId(), command.referenceId(), command.sourceAccount(),
                    command.settlementAccount(), command.amount(), command.currency());
        }

        HoldSnapshot hold = ledgerHolds.findForUpdate(command.holdId()).orElse(null);
        if (hold == null) {
            return storeCommandResult(command, false, "HOLD_NOT_FOUND", null, null, null);
        }
        if (!matches(hold, command)) {
            return storeCommandResult(command, false, "HOLD_PAYLOAD_CONFLICT", null, null, null);
        }
        String expected = "HOLD".equals(command.action()) ? "HOLD_PENDING" : "HELD";
        if (!expected.equals(hold.status())) {
            return storeCommandResult(command, false, "HOLD_STATE_CONFLICT", null, null, null);
        }

        // Lock hold first, then both balances in account-ID order.
        Map<Long, BalanceSnapshot> balances = accountBalances
                .findForUpdateByAccountIdIn(List.of(command.sourceAccount(), command.settlementAccount()));
        BalanceSnapshot source = balances.get(command.sourceAccount());
        BalanceSnapshot settlement = balances.get(command.settlementAccount());
        boolean release = "RELEASE".equals(command.action());
        if (source == null
                || !source.currency().trim().equals(command.currency())
                || (!release && (settlement == null || !settlement.currency().trim().equals(command.currency())))) {
            return rejectBalanceCommand(command, "ACCOUNT_OR_CURRENCY_INVALID");
        }
        if ("HOLD".equals(command.action()) && source.balance() - source.heldAmount() < command.amount()) {
            return rejectBalanceCommand(command, "INSUFFICIENT_FUNDS");
        }
        if (!"HOLD".equals(command.action()) && source.heldAmount() < command.amount()) {
            return rejectBalanceCommand(command, "HELD_BALANCE_MISMATCH");
        }

        long sourceAfter = source.balance();
        Long settlementAfter = settlement == null ? null : settlement.balance();
        UUID transactionId = null;
        String status;
        switch (command.action()) {
            case "HOLD" -> {
                accountBalances.holdAmount(command.sourceAccount(), command.amount());
                status = "HELD";
            }
            case "POST" -> {
                try {
                    settlementAfter = Math.addExact(settlement.balance(), command.amount());
                } catch (ArithmeticException overflow) {
                    return rejectBalanceCommand(command, "BALANCE_OVERFLOW");
                }
                sourceAfter = Math.subtractExact(source.balance(), command.amount());
                accountBalances.postDebit(command.sourceAccount(), sourceAfter, command.amount());
                accountBalances.credit(command.settlementAccount(), settlementAfter);
                transactionId = UUID.randomUUID();
                journal.recordTransferEntries(transactionId, command, sourceAfter, settlementAfter);
                status = "POSTED";
            }
            case "RELEASE" -> {
                accountBalances.releaseAmount(command.sourceAccount(), command.amount());
                status = "RELEASED";
            }
            default -> throw new IllegalArgumentException("Unsupported account action");
        }

        ledgerHolds.updateStatus(command.holdId(), status, transactionId);
        recordBalanceOperation(command, true);
        return storeCommandResult(command, true, null, sourceAfter, settlementAfter,
                transactionId == null ? null : transactionId.toString());
    }

    /**
     * Direct single-account debit/credit for the deb_cred performance flow, straight onto the real
     * account_balance rows. No idempotency bookkeeping here: the worker's balance_update_attempt
     * table is the only ledger for that.
     */
    @Transactional
    public AccountAdjustmentReply executeAdjustment(AccountAdjustmentCommand command) {
        command.validate();
        AccountAdjustmentReply reply = applyAdjustment(command, UUID.randomUUID().toString());
        // Profiling: keep the account_balance row lock for a moment so pg_stat_activity shows it.
        TransactionProfilingSupport.holdTransactionOpenForProfiling(entityManager, lockHoldSeconds);
        return reply;
    }

    public List<AccountBalanceView> findBalances(List<Long> accountIds) {
        return accountBalances.findViewsByAccountIdIn(accountIds);
    }

    private AccountAdjustmentReply applyAdjustment(AccountAdjustmentCommand command, String commandId) {
        boolean succeeded;
        String failureCode = null;
        Long balanceAfter = null;
        String ledgerTxnId = null;
        switch (command.direction()) {
            case "CREDIT" -> {
                if (accountBalances.creditAmount(command.accountId(), command.amount()) == 0) {
                    failureCode = "ACCOUNT_NOT_FOUND";
                    succeeded = false;
                } else {
                    succeeded = true;
                    ledgerTxnId = UUID.randomUUID().toString();
                }
            }
            case "DEBIT" -> {
                if (accountBalances.debit(command.accountId(), command.amount()) == 0) {
                    boolean exists = accountBalances
                            .findViewsByAccountIdIn(List.of(command.accountId())).stream()
                            .anyMatch(view -> view.accountId().equals(command.accountId()));
                    failureCode = exists ? "INSUFFICIENT_FUNDS" : "ACCOUNT_NOT_FOUND";
                    succeeded = false;
                } else {
                    succeeded = true;
                    ledgerTxnId = UUID.randomUUID().toString();
                }
            }
            default -> throw new IllegalArgumentException(
                    "Unsupported direction: " + command.direction());
        }
        if (succeeded) {
            balanceAfter = accountBalances.findViewsByAccountIdIn(List.of(command.accountId())).stream()
                    .findFirst()
                    .map(AccountBalanceView::balance)
                    .orElse(null);
        }
        return new AccountAdjustmentReply(command.messageId(), commandId, command.operationKey(),
                command.accountId(), command.direction(), succeeded, failureCode, balanceAfter, ledgerTxnId,
                1);
    }

    private AccountReply rejectBalanceCommand(AccountCommand command, String reason) {
        String status = "HOLD".equals(command.action()) ? "REJECTED" : command.action() + "_REJECTED";
        ledgerHolds.reject(command.holdId(), status, reason);
        recordBalanceOperation(command, false);
        return storeCommandResult(command, false, reason, null, null, null);
    }

    private void recordBalanceOperation(AccountCommand command, boolean success) {
        ledgerOperations.record(command.operationKey(), command.holdId(), command.messageId(), command.action(),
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
        AccountReply reply = new AccountReply(id, command.messageId(), command.operationKey(), command.holdId(),
                command.action(), success, reason, source, settlement, 1, command, transactionId);
        try {
            accountInbox.updateResponse(command.operationKey(), mapper.writeValueAsString(reply));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot store account reply", error);
        }
        return reply;
    }

    private boolean matches(HoldSnapshot hold, AccountCommand c) {
        return hold.referenceId().equals(c.referenceId())
                && hold.accountId().equals(c.sourceAccount())
                && hold.settlementAccount().equals(c.settlementAccount())
                && hold.amount() == c.amount()
                && hold.currency().equals(c.currency());
    }
}
