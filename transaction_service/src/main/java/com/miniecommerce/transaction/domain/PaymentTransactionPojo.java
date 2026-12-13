package com.miniecommerce.transaction.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.List;

import com.miniecommerce.common.domain.SagaStepFail;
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
            String messageId,
            String operationKey,
            String holdId,
            String referenceId,
            String action,
            Long sourceAccount,
            Long settlementAccount,
            long amount,
            String currency,
            int schemaVersion,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
        public AccountCommand {
            sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        }

        public AccountCommand(
                String messageId, String operationKey, String holdId,
                String referenceId, String action, Long sourceAccount, Long settlementAccount,
                long amount, String currency, int schemaVersion) {
            this(messageId, operationKey, holdId, referenceId, action, sourceAccount, settlementAccount, amount, currency, schemaVersion, List.of());
        }


        public void validate() {
            if (schemaVersion != 1 || messageId == null || messageId.isBlank() || messageId.length() > 64
                    || holdId == null || holdId.isBlank() || holdId.length() > 64
                    || referenceId == null || referenceId.isBlank() || referenceId.length() > 64
                    || !java.util.Set.of("HOLD", "POST", "RELEASE").contains(action == null ? "" : action)
                    || !(referenceId + ":" + action.toLowerCase(java.util.Locale.ROOT)).equals(operationKey)
                    || sourceAccount == null || settlementAccount == null || sourceAccount.equals(settlementAccount)
                    || amount <= 0 || currency == null || !currency.matches("[A-Z]{3}")) {
                throw new IllegalArgumentException("Invalid account command");
            }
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
            String action,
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
