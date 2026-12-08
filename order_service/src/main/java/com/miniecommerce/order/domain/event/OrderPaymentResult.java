package com.miniecommerce.order.domain.event;

/** Final payment result emitted by payment_order_service after the worker saga finishes. */
public record OrderPaymentResult(
    Long orderId,
    String status,
    String sagaState,
    String ledgerHoldId,
    String ledgerTxnId,
    long sagaVersion) {

  public static final String SUCCEEDED = "SUCCEEDED";
  public static final String FAILED = "FAILED";

  public boolean paid() {
    return SUCCEEDED.equals(status);
  }
}
