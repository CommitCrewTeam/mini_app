package com.miniecommerce.order.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import com.miniecommerce.common.domain.SagaStepFail;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.util.List;

/**
 * Shared data carriers for the order saga (inventory + payment hops).
 */
public final class OrderFlowPojo {
    private OrderFlowPojo() {
    }

    /**
     * Stable messageId across retries; orderId is the business idempotency key.
     */
    public record ReserveStockCommand(
            String messageId,
            Long orderId,
            int schemaVersion,
            List<Item> items,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
        public ReserveStockCommand {
            sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        }

        public ReserveStockCommand(
                String messageId, Long orderId, int schemaVersion, List<Item> items) {
            this(messageId, orderId, schemaVersion, items, List.of());
        }

        public record Item(Long phoneId,
                int quantity) {
        }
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
     * Asks shipping_service to create one shipment for a paid order; order id is the key.
     */
    public record ShipmentCommand(
            @NotNull Long orderId,
            @NotNull Long customerId,
            String shippingMethodCode,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
        public ShipmentCommand {
            sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        }

        public ShipmentCommand(Long orderId, Long customerId, String shippingMethodCode) {
            this(orderId, customerId, shippingMethodCode, List.of());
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
            Long id,
            PaymentStatus status,
            String ledgerHoldId,
            String ledgerTxnId) {
    }
}
