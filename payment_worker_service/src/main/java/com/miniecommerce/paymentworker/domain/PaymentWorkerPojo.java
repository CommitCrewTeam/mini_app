package com.miniecommerce.paymentworker.domain;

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
 * Shared data carriers for the payment worker flow.
 */
public final class PaymentWorkerPojo {
    private PaymentWorkerPojo() {
    }

    /**
     * Stable order reference is the idempotency key at every hop; amounts are minor units.
     */
    public record PaymentCommand(
            @NotBlank @Size(max = 64) String orderId,
            @NotNull @JsonAlias("sourceAccountId") Long sourceAccount,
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

    /**
     * Worker saga states plus the transaction-service response states that arrive over HTTP.
     *
     * <p>Money moves only in two places: HOLD at the start, then POST after the partner has
     * authorized and captured. A partner decline sends the saga to REVERSAL_PENDING, which
     * releases the hold without touching the ledger.
     */
    public enum PaymentStatus {
        PENDING,
        AUTHORIZATION_PENDING,
        AUTHORIZED,
        CAPTURE_PENDING,
        CAPTURED,
        SUCCEEDED,
        REFUND_PENDING,
        REFUNDED,
        REVERSAL_PENDING,
        REVERSED,
        FAILED,
        UNKNOWN,

        // Payment-transaction service response states.
        HOLD_PENDING,
        HELD,
        POST_PENDING,
        RELEASE_PENDING,

        // Legacy saga states kept for old local rows and the previous unit tests.
        @Deprecated
        PAYMENT_PENDING,
        @Deprecated
        PROCESSING,
        @Deprecated
        SENT;

        public boolean terminal() {
            return this == SUCCEEDED || this == REFUNDED || this == REVERSED || this == FAILED;
        }
    }

    public record PaymentView(
            String id,
            PaymentStatus status,
            String ledgerHoldId,
            String ledgerTxnId) {
    }
}
