package com.miniecommerce.inventory.domain.event;

/**
 * Event published by inventory after stock reservation succeeds. orderId is the correlation id back
 * to the order saga.
 */
public record StockReservedEvent(
    String messageId, String orderId, String status, int schemaVersion) {

  public static final String RESERVED = "RESERVED";
  public static final String REJECTED = "REJECTED";
}
