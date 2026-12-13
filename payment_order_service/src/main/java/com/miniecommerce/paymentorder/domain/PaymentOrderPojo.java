package com.miniecommerce.paymentorder.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.List;

import com.miniecommerce.common.domain.SagaStepFail;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/**
 * Shared data carriers for the payment order flow.
 */
public final class PaymentOrderPojo {
    private PaymentOrderPojo() {
    }

    /**
     * Stable order reference is the idempotency key at every hop; amounts are minor units.
     */
    public record PaymentCommand(
            @NotNull Long orderId,
            @NotNull Long sourceAccountId,
            @Positive long amount,
            @Pattern(regexp = "[A-Z]{3}") @NotNull String currency,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
        public PaymentCommand {
            sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        }

        public PaymentCommand(
                Long orderId,
                Long sourceAccountId,
                long amount,
                String currency) {
            this(orderId, sourceAccountId, amount, currency, List.of());
        }
    }

    /**
     * payment_order's own state machine; other services' states never appear in this enum.
     */
    public enum PaymentStatus {
        PENDING, PROCESSING, SUCCEEDED, FAILED;

        public boolean terminal() {
            return this == SUCCEEDED || this == FAILED;
        }
    }

    public record PaymentView(
            Long id,
            PaymentStatus status,
            String ledgerHoldId,
            String ledgerTxnId,
            long paymentWorkerSagaVersion,
            String paymentWorkerSagaState) {
    }
}
