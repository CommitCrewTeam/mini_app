package com.miniecommerce.paymentorder.domain.event;

/** Versioned fact emitted by the payment saga, not a command to move money. */
public record PaymentStatusChanged(
    Long paymentOrderId,
    long sagaVersion,
    String sagaState,
    String status,
    String ledgerHoldId,
    String ledgerTxnId) {}
