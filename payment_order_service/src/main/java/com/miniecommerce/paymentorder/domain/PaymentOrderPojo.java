package com.miniecommerce.paymentorder.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Shared data carriers for the payment order flow. */
public final class PaymentOrderPojo {
    private PaymentOrderPojo() { }

    /** Stable order reference is the idempotency key at every hop; amounts are minor units. */
    public record PaymentCommand(
            @NotBlank @Size(max = 64) String orderId,
            @NotNull UUID sourceAccount,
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
            String id, PaymentStatus status, String ledgerHoldId, String ledgerTxnId, long sagaVersion, String sagaState) {
        public PaymentView(String id, PaymentStatus status, String ledgerHoldId, String ledgerTxnId) {
            this(id, status, ledgerHoldId, ledgerTxnId, 0, null);
        }
    }
}
