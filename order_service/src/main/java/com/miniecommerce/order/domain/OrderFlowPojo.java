package com.miniecommerce.order.domain;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import java.util.List;

/** Shared data carriers for the order saga (inventory + payment hops). */
public final class OrderFlowPojo {
    private OrderFlowPojo() { }

    /** Stable messageId across retries; orderId is the business idempotency key. */
    public record ReserveStockCommand(
            String messageId, Long orderId, int schemaVersion, List<Item> items) {
        public record Item(Long productId, int quantity) { }
    }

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
            Long id, PaymentStatus status, String ledgerHoldId, String ledgerTxnId) { }
}
