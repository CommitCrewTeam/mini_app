package com.miniecommerce.paymentorder.domain.event;

/** Final payment result published from payment_order_service to order_service. */
public record OrderPaymentResult(
    Long orderId,
    String status,
    String sagaState,
    String ledgerHoldId,
    String ledgerTxnId,
    long sagaVersion) {}
