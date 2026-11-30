package com.miniecommerce.common.messaging;

import java.util.List;

/** Stable messageId across retries; orderId is the business idempotency key. */
public record ReserveStock(String messageId, String orderId, int schemaVersion, List<Item> items) {
    public record Item(long phoneId, int quantity) {}
}
