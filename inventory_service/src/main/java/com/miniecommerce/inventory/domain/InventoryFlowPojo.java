package com.miniecommerce.inventory.domain;

import java.util.List;

/** Shared data carriers for the stock reservation flow. */
public final class InventoryFlowPojo {
    private InventoryFlowPojo() { }

    /** Stable messageId across retries; orderId is the business idempotency key. */
    public record ReserveStockCommand(
            String messageId, String orderId, int schemaVersion, List<Item> items) {
        public record Item(long phoneId, int quantity) { }
    }
}
