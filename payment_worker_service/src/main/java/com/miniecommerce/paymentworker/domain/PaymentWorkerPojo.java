package com.miniecommerce.paymentworker.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** Shared data carriers for the payment worker flow. */
public final class PaymentWorkerPojo {
    private PaymentWorkerPojo() { }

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
            String id, PaymentStatus status, String ledgerHoldId, String ledgerTxnId) { }
}
