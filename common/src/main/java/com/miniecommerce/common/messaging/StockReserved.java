package com.miniecommerce.common.messaging;

/**
 * Reply published by inventory to the shared saga reply topic.
 * orderId is the correlation id back to the order saga.
 */
public record StockReserved(
        String messageId,
        String orderId,
        String status,
        int schemaVersion) {

    public static final String RESERVED = "RESERVED";
    public static final String REJECTED = "REJECTED";
}
