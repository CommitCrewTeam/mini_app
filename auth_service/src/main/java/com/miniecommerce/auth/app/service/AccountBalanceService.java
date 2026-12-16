package com.miniecommerce.auth.app.service;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.auth.app.mapper.AccountBalanceMapper;
import com.miniecommerce.auth.app.port.outbound.persistence.AccountBalancePort;
import com.miniecommerce.auth.app.port.outbound.persistence.AccountInboxPort;
import com.miniecommerce.auth.app.port.outbound.persistence.LedgerHoldPort;
import com.miniecommerce.auth.app.port.outbound.persistence.LedgerOperationPort;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentOutcome;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommandOutcome;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountInboxClaim;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountInboxEntry;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentReply;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceView;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountReply;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceAdjustment;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceChangeResult;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceHold;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceRelease;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceTransfer;
import com.miniecommerce.auth.domain.LedgerPojo.HoldCheck;
import com.miniecommerce.auth.domain.LedgerPojo.HoldCheckResult;
import com.miniecommerce.auth.domain.LedgerPojo.HoldRejection;
import com.miniecommerce.auth.domain.LedgerPojo.HoldStatusChange;
import com.miniecommerce.auth.domain.LedgerPojo.LedgerOperation;
import com.miniecommerce.auth.domain.LedgerPojo.LedgerTransfer;
import com.miniecommerce.auth.domain.enums.AccountFailureCode;
import com.miniecommerce.auth.domain.enums.HoldStatus;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.transaction.profiling.TransactionProfilingSupport;
import jakarta.persistence.EntityManager;
import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Value;

@Service
public class AccountBalanceService {
    private final AccountInboxPort accountInbox;
    private final LedgerHoldPort ledgerHolds;
    private final LedgerOperationPort ledgerOperations;
    private final AccountBalancePort accountBalances;
    private final AccountJournalService journal;
    private final ObjectMapper mapper;
    private final AccountBalanceMapper accountMapper;
    private final EntityManager entityManager;
    private final Validator validator;
    private final int lockHoldSeconds;

    public AccountBalanceService(
            AccountInboxPort accountInbox,
            LedgerHoldPort ledgerHolds,
            LedgerOperationPort ledgerOperations,
            AccountBalancePort accountBalances,
            ObjectMapper mapper,
            AccountBalanceMapper accountMapper,
            AccountJournalService journal,
            EntityManager entityManager,
            Validator validator,
            @Value("${app.adjustment.lock-hold-seconds:1}") int lockHoldSeconds) {
        this.accountInbox = accountInbox;
        this.ledgerHolds = ledgerHolds;
        this.ledgerOperations = ledgerOperations;
        this.accountBalances = accountBalances;
        this.mapper = mapper;
        this.accountMapper = accountMapper;
        this.journal = journal;
        this.entityManager = entityManager;
        this.validator = validator;
        this.lockHoldSeconds = lockHoldSeconds;
    }

    @Transactional
    @FlowStep(flow = "place_order", id = "auth.balance_command")
    @KeyTakeWay(type = KeyTakeWayType.SEMANTIC_LOCK,
            message = "HOLD requires HOLD_PENDING; POST/RELEASE require HELD. Checking the hold state under its row lock prevents conflicting settlement after POSTED or RELEASED.")
    public AccountReply executeBalanceCommand(AccountCommand command) {
        validate(command, "Invalid account command");
        AccountInboxClaim claim = accountInbox.claim(AccountInboxEntry.of(command));
        if (!claim.inserted()) {
            if (claim.conflict()) {
                throw new IllegalArgumentException("Account command idempotency conflict");
            }
            try {
                return mapper.readValue(claim.response(), AccountReply.class);
            } catch (JsonProcessingException error) {
                throw new IllegalStateException("Invalid stored account reply", error);
            }
        }

        HoldCheckResult holdResult = ledgerHolds.check(HoldCheck.of(command));
        if (!holdResult.accepted()) {
            return storeCommandResult(command, AccountCommandOutcome.rejected(holdResult.failureCode()));
        }

        BalanceChangeResult balanceResult = switch (command.action()) {
            case HOLD -> accountBalances.hold(BalanceHold.of(command));
            case POST -> accountBalances.post(BalanceTransfer.of(command));
            case RELEASE -> accountBalances.release(BalanceRelease.of(command));
        };
        if (!balanceResult.succeeded()) {
            return rejectBalanceCommand(command, balanceResult.failureCode());
        }

        UUID transactionId = null;
        HoldStatus status;
        switch (command.action()) {
            case HOLD -> status = HoldStatus.HELD;
            case POST -> {
                transactionId = UUID.randomUUID();
                journal.recordTransferEntries(LedgerTransfer.of(
                        transactionId, command,
                        balanceResult.sourceBalance(), balanceResult.settlementBalance()));
                status = HoldStatus.POSTED;
            }
            case RELEASE -> status = HoldStatus.RELEASED;
            default -> throw new IllegalArgumentException("Unsupported account action");
        }

        ledgerHolds.updateStatus(HoldStatusChange.of(command, status, transactionId));
        recordBalanceOperation(command, true);
        return storeCommandResult(command, AccountCommandOutcome.success(
                balanceResult.sourceBalance(),
                balanceResult.settlementBalance(),
                transactionId == null ? null : transactionId.toString()));
    }

    /**
     * Direct single-account debit/credit for the deb_cred performance flow, straight onto the real
     * account_balance rows. No idempotency bookkeeping here: the worker's balance_update_attempt
     * table is the only ledger for that.
     */
    @Transactional
    public AccountAdjustmentReply executeAdjustment(AccountAdjustmentCommand command) {
        validate(command, "Invalid account adjustment command");
        AccountAdjustmentReply reply = applyAdjustment(command, UUID.randomUUID().toString());
        // Profiling: keep the account_balance row lock for a moment so pg_stat_activity shows it.
        TransactionProfilingSupport.holdTransactionOpenForProfiling(entityManager, lockHoldSeconds);
        return reply;
    }

    public List<AccountBalanceView> findBalances(List<Long> accountIds) {
        return accountBalances.findViewsByAccountIdIn(accountIds);
    }

    private void validate(Object command, String message) {
        if (!validator.validate(command).isEmpty()) {
            throw new IllegalArgumentException(message);
        }
    }

    private AccountAdjustmentReply applyAdjustment(AccountAdjustmentCommand command, String commandId) {
        var result = accountBalances.adjust(BalanceAdjustment.of(command));
        return accountMapper.toAdjustmentReply(
                command, AccountAdjustmentOutcome.of(commandId, result));
    }

    private AccountReply rejectBalanceCommand(AccountCommand command, AccountFailureCode reason) {
        ledgerHolds.reject(HoldRejection.of(command, reason));
        recordBalanceOperation(command, false);
        return storeCommandResult(command, AccountCommandOutcome.rejected(reason));
    }

    private void recordBalanceOperation(AccountCommand command, boolean success) {
        ledgerOperations.record(LedgerOperation.of(command, success));
    }

    private AccountReply storeCommandResult(AccountCommand command, AccountCommandOutcome outcome) {
        String id = UUID.randomUUID().toString();
        AccountReply reply = accountMapper.toReply(command, id, outcome);
        try {
            accountInbox.updateResponse(command.operationKey(), mapper.writeValueAsString(reply));
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot store account reply", error);
        }
        return reply;
    }
}
