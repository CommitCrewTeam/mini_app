package com.miniecommerce.auth.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import com.miniecommerce.auth.domain.enums.AccountAction;
import com.miniecommerce.auth.domain.enums.AccountFailureCode;
import com.miniecommerce.auth.domain.enums.Direction;
import com.miniecommerce.common.domain.SagaStepFail;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Shared data carriers for the account/ledger payment flow.
 */
public final class AccountPaymentPojo {
    private AccountPaymentPojo() {
    }

    public record AccountCommand(
            @NotBlank @Size(max = 64) String messageId,
            String operationKey,
            @NotBlank @Size(max = 64) String holdId,
            @NotBlank @Size(max = 64) String referenceId,
            @NotNull AccountAction action,
            @NotNull @Positive Long sourceAccount,
            @NotNull @Positive Long settlementAccount,
            @Positive long amount,
            @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
            @Min(1) @Max(1) int schemaVersion,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
        public AccountCommand {
            sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        }

        public AccountCommand(
                String messageId, String operationKey, String holdId,
                String referenceId, AccountAction action, Long sourceAccount, Long settlementAccount,
                long amount, String currency, int schemaVersion) {
            this(messageId, operationKey, holdId, referenceId, action, sourceAccount, settlementAccount, amount, currency, schemaVersion, List.of());
        }

        @AssertTrue(message = "operationKey must equal referenceId:action")
        public boolean isOperationKeyValid() {
            return referenceId != null && action != null && operationKey != null
                    && (referenceId + ":" + action.suffix()).equals(operationKey);
        }

        @AssertTrue(message = "sourceAccount and settlementAccount must differ")
        public boolean isTransferValid() {
            return sourceAccount == null || settlementAccount == null
                    || !sourceAccount.equals(settlementAccount);
        }

        // Excludes transport ID so a redelivered business operation is still idempotent.
        public String fingerprint() {
            return holdId + "|" + referenceId + "|" + action + "|" + sourceAccount + "|"
                    + settlementAccount + "|" + amount + "|" + currency
                    + (sagaStepFail.isEmpty() ? "" : "|" + sagaStepFail);
        }
    }

    public record AccountReply(
            String messageId,
            String commandId,
            String operationKey,
            String holdId,
            AccountAction action,
            boolean succeeded,
            AccountFailureCode failureCode,
            Long sourceBalance,
            Long settlementBalance,
            int schemaVersion,
            AccountCommand command,
            String ledgerTxnId) {
    }

    /**
     * Single-account debit/credit from deb_cred_worker_service; no hold flow, hits account_balance.
     */
    public record AccountAdjustmentCommand(
            @NotBlank String messageId,
            @NotBlank @Size(max = 100) String operationKey,
            @NotNull @Positive Long accountId,
            @NotNull Direction direction,
            @Positive long amount,
            @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
            @Min(1) @Max(1) int schemaVersion) {
    }

    /**
     * Outcome of the single-statement direct balance adjustment; failureCode is null on success.
     */
    public record AccountBalanceAdjustmentResult(AccountFailureCode failureCode,
            Long balanceAfter) {
    }

    /**
     * Native projection for the single-statement balance adjustment row.
     */
    public interface AdjustmentRow {
        String getFailureCode();

        Long getBalanceAfter();
    }

    /**
     * Native projection for the single-statement HOLD/POST/RELEASE result.
     */
    public interface BalanceChangeRow {
        String getFailureCode();

        Long getSourceBalance();

        Long getSettlementBalance();
    }

    /**
     * Native projection for the atomic inbox claim/read result.
     */
    public interface AccountInboxClaimRow {
        Boolean getInserted();

        Long getVisibleCount();

        Boolean getConflict();

        String getResponse();
    }

    public record AccountAdjustmentReply(
            String messageId,
            String commandId,
            String operationKey,
            Long accountId,
            Direction direction,
            boolean succeeded,
            AccountFailureCode failureCode,
            Long balanceAfter,
            String ledgerTxnId,
            int schemaVersion) {
    }

    /**
     * Read-only balance snapshot returned by the internal query endpoint.
     */
    public record AccountBalanceView(
            Long accountId,
            long balance,
            long heldAmount,
            String currency,
            Long version,
            Instant updatedAt) {
    }

    // ----- Account balance commands, idempotency and outcomes -----

    public record AccountInboxEntry(String messageId,
            String operationKey,
            String fingerprint) {

        public static AccountInboxEntry of(AccountCommand command) {
            return new AccountInboxEntry(command.messageId(), command.operationKey(), command.fingerprint());
        }
    }

    public record AccountInboxClaim(boolean inserted,
            boolean conflict,
            String response) {
    }

    public record BalanceAdjustment(Long accountId,
            Direction direction,
            long amount) {

        public BalanceAdjustment {
            Objects.requireNonNull(accountId, "accountId");
            Objects.requireNonNull(direction, "direction");
            if (amount <= 0) {
                throw new IllegalArgumentException("Amount must be positive");
            }
        }

        public static BalanceAdjustment of(AccountAdjustmentCommand command) {
            return new BalanceAdjustment(command.accountId(), command.direction(), command.amount());
        }
    }

    public record BalanceHold(Long sourceAccount,
            Long settlementAccount,
            long amount,
            String currency) {

        public static BalanceHold of(AccountCommand command) {
            return new BalanceHold(
                    command.sourceAccount(), command.settlementAccount(),
                    command.amount(), command.currency());
        }
    }

    public record BalanceTransfer(Long sourceAccount,
            Long settlementAccount,
            long amount,
            String currency) {

        public static BalanceTransfer of(AccountCommand command) {
            return new BalanceTransfer(
                    command.sourceAccount(), command.settlementAccount(),
                    command.amount(), command.currency());
        }
    }

    public record BalanceRelease(Long sourceAccount,
            Long settlementAccount,
            long amount,
            String currency) {

        public static BalanceRelease of(AccountCommand command) {
            return new BalanceRelease(
                    command.sourceAccount(), command.settlementAccount(),
                    command.amount(), command.currency());
        }
    }

    public record BalanceChangeResult(AccountFailureCode failureCode,
            Long sourceBalance,
            Long settlementBalance) {

        public boolean succeeded() {
            return failureCode == null;
        }
    }

    public record AccountCommandOutcome(
            boolean succeeded,
            AccountFailureCode failureCode,
            Long sourceBalance,
            Long settlementBalance,
            String ledgerTxnId) {

        public static AccountCommandOutcome success(
                long sourceBalance, Long settlementBalance, String ledgerTxnId) {
            return new AccountCommandOutcome(true, null, sourceBalance, settlementBalance, ledgerTxnId);
        }

        public static AccountCommandOutcome rejected(AccountFailureCode failureCode) {
            return new AccountCommandOutcome(false, failureCode, null, null, null);
        }
    }

    public record AccountAdjustmentOutcome(
            String commandId,
            AccountBalanceAdjustmentResult balanceResult,
            String ledgerTxnId) {

        public static AccountAdjustmentOutcome of(
                String commandId, AccountBalanceAdjustmentResult balanceResult) {
            String ledgerTxnId = balanceResult.failureCode() == null
                    ? UUID.randomUUID().toString() : null;
            return new AccountAdjustmentOutcome(commandId, balanceResult, ledgerTxnId);
        }
    }
}
