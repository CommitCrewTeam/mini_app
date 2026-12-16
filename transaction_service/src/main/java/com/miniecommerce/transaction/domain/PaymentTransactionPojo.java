package com.miniecommerce.transaction.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.List;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.transaction.domain.enums.AccountAction;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Shared data carriers for the payment transaction flow.
 */
public final class PaymentTransactionPojo {
    private PaymentTransactionPojo() {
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
            String failureCode,
            Long sourceBalance,
            Long settlementBalance,
            int schemaVersion,
            AccountCommand command,
            String ledgerTxnId) {
    }

    /**
     * Stable order reference is the idempotency key at every hop; amounts are minor units.
     */
    public record PaymentCommand(
            @NotBlank @Size(max = 64) String orderId,
            @NotNull Long sourceAccount,
            @Positive long amount,
            @Pattern(regexp = "[A-Z]{3}") @NotNull String currency,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
        public PaymentCommand {
            sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        }

        public PaymentCommand(
                String orderId,
                Long sourceAccount,
                long amount,
                String currency) {
            this(orderId, sourceAccount, amount, currency, List.of());
        }
    }

    public enum PaymentStatus {
        PENDING, HOLD_PENDING, HELD, PAYMENT_PENDING, PROCESSING, SENT, UNKNOWN,
        POST_PENDING, RELEASE_PENDING, SUCCEEDED, FAILED;

        public boolean terminal() {
            return this == SUCCEEDED || this == FAILED;
        }
    }

    public record PaymentView(
            String id,
            PaymentStatus status,
            String ledgerHoldId,
            String ledgerTxnId) {
    }
}
