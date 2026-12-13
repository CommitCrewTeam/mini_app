package com.miniecommerce.inventory.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import com.miniecommerce.common.domain.SagaStepFail;

import java.util.List;

/**
 * Shared data carriers for the stock reservation flow.
 */
public final class InventoryFlowPojo {
    private InventoryFlowPojo() {
    }

    /**
     * Stable messageId across retries; orderId is the business idempotency key.
     */
    public record ReserveStockCommand(
            String messageId,
            String orderId,
            int schemaVersion,
            List<Item> items,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
        public ReserveStockCommand {
            sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        }

        public ReserveStockCommand(
                String messageId, String orderId, int schemaVersion, List<Item> items) {
            this(messageId, orderId, schemaVersion, items, List.of());
        }

        public record Item(@JsonAlias("productId") long phoneId,
                int quantity) {
        }
    }

    /**
     * One stock line kept in a reservation, used when the reservation is released.
     */
    public record ReservationItem(long phoneId,
            int quantity) {
    }
}
