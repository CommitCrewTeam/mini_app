package com.miniecommerce.common.messaging;

/** Command published by the order saga after inventory reserved the stock. */
public record ProcessPayment(
        String messageId,
        String orderId,
        String customerId,
        long amount,
        int schemaVersion) {
}
