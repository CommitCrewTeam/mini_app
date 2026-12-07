package com.miniecommerce.paymentorder.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

/** Shared data carriers for the payment order flow. */
public final class PaymentOrderPojo {
    private PaymentOrderPojo() { }

    /** Stable order reference is the idempotency key at every hop; amounts are minor units. */
    public record PaymentCommand(
            @NotNull Long orderId,
            @NotNull Long sourceAccountId,
            @Positive long amount,
            @Pattern(regexp = "[A-Z]{3}") @NotNull String currency) { }

    public enum PaymentStatus {
        PENDING, HOLD_PENDING, HELD, PAYMENT_PENDING, PROCESSING, SENT, UNKNOWN,
        POST_PENDING, RELEASE_PENDING, SUCCEEDED, FAILED;

        public boolean terminal() {
            return this == SUCCEEDED || this == FAILED;
        }
    }

    public record PaymentView(
            Long id, PaymentStatus status, String ledgerHoldId, String ledgerTxnId, long sagaVersion, String sagaState) {
        public PaymentView(Long id, PaymentStatus status, String ledgerHoldId, String ledgerTxnId) {
            this(id, status, ledgerHoldId, ledgerTxnId, 0, null);
        }
    }
}
