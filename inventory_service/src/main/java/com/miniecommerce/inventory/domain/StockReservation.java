package com.miniecommerce.inventory.domain;

/**
 * Durable, one-per-order record of the stock reservation outcome.
 */
public record StockReservation(
        String orderId,
        String messageId,
        String fingerprint,
        String status) {

    public static final String PROCESSING = "PROCESSING";
    public static final String RESERVED = "RESERVED";
    public static final String REJECTED = "REJECTED";
    public static final String COMMITTED = "COMMITTED";
    public static final String RELEASED = "RELEASED";
}
