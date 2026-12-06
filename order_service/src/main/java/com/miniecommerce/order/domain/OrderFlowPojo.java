package com.miniecommerce.order.domain;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;

/** Shared data carriers for the order saga (inventory + payment hops). */
public final class OrderFlowPojo {
    private OrderFlowPojo() { }

    /** Stable messageId across retries; orderId is the business idempotency key. */
    public record ReserveStockCommand(
            String messageId, String orderId, int schemaVersion, List<Item> items) {
        public record Item(long phoneId, int quantity) { }
    }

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
