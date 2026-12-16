package com.miniecommerce.auth.domain;

import java.util.UUID;

import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import com.miniecommerce.auth.domain.enums.AccountAction;
import com.miniecommerce.auth.domain.enums.AccountFailureCode;
import com.miniecommerce.auth.domain.enums.Direction;
import com.miniecommerce.auth.domain.enums.HoldStatus;
import com.miniecommerce.auth.domain.enums.LedgerEntryType;
import com.miniecommerce.auth.domain.enums.OperationStatus;

/**
 * Shared ledger snapshots, holds and journal data carriers.
 */
public final class LedgerPojo {
    private LedgerPojo() {
    }

    public record BalanceSnapshot(Long accountId,
            String currency,
            long balance,
            long heldAmount) {
    }

    public record HoldSnapshot(
            String id,
            String referenceId,
            Long accountId,
            Long settlementAccount,
            long amount,
            String currency,
            HoldStatus status) {
    }

    /**
     * Native projection for the atomic hold create/lock/validate result.
     */
    public interface HoldCheckRow {
        String getId();

        String getReferenceId();

        Long getAccountId();

        Long getSettlementAccount();

        Long getAmount();

        String getCurrency();

        String getStatus();

        String getFailureCode();
    }

    public record HoldCheck(
            String holdId,
            String referenceId,
            Long accountId,
            Long settlementAccount,
            long amount,
            String currency,
            HoldStatus expectedStatus,
            boolean createIfAbsent) {

        public static HoldCheck of(AccountCommand command) {
            return new HoldCheck(
                    command.holdId(),
                    command.referenceId(),
                    command.sourceAccount(),
                    command.settlementAccount(),
                    command.amount(),
                    command.currency(),
                    HoldStatus.expectedFor(command.action()),
                    command.action() == AccountAction.HOLD);
        }
    }

    public record HoldCheckResult(AccountFailureCode failureCode,
            HoldSnapshot hold) {

        public static HoldCheckResult rejected(AccountFailureCode failureCode) {
            return new HoldCheckResult(failureCode, null);
        }

        public boolean accepted() {
            return failureCode == null;
        }
    }

    public record HoldRejection(String holdId,
            HoldStatus status,
            AccountFailureCode failureCode) {

        public static HoldRejection of(AccountCommand command, AccountFailureCode failureCode) {
            return new HoldRejection(command.holdId(), HoldStatus.rejectedFor(command.action()), failureCode);
        }
    }

    public record HoldStatusChange(String holdId,
            HoldStatus status,
            UUID ledgerTxnId) {

        public static HoldStatusChange of(AccountCommand command, HoldStatus status, UUID ledgerTxnId) {
            return new HoldStatusChange(command.holdId(), status, ledgerTxnId);
        }
    }

    public record LedgerOperation(String operationKey,
            String holdId,
            String messageId,
            AccountAction action,
            OperationStatus status) {

        public static LedgerOperation of(AccountCommand command, boolean success) {
            return new LedgerOperation(
                    command.operationKey(), command.holdId(), command.messageId(),
                    command.action(),
                    success ? OperationStatus.SUCCEEDED : OperationStatus.REJECTED);
        }
    }

    public record LedgerTransfer(
            UUID transactionId,
            AccountCommand command,
            long sourceBalanceAfter,
            long settlementBalanceAfter) {

        public static LedgerTransfer of(
                UUID transactionId, AccountCommand command,
                long sourceBalanceAfter, long settlementBalanceAfter) {
            return new LedgerTransfer(transactionId, command, sourceBalanceAfter, settlementBalanceAfter);
        }
    }

    public record LedgerTransactionEntry(
            UUID transactionId,
            Long accountId,
            Direction direction,
            long amount,
            String currency,
            long balanceAfter,
            LedgerEntryType type,
            String idempotencyKey,
            String referenceId) {

        public static LedgerTransactionEntry transfer(
                UUID transactionId, AccountCommand command,
                Long accountId, Direction direction, long balanceAfter) {
            return new LedgerTransactionEntry(
                    transactionId, accountId, direction, command.amount(), command.currency(),
                    balanceAfter, LedgerEntryType.TRANSFER, command.operationKey(), command.referenceId());
        }
    }
}
