package com.miniecommerce.paymentworker.domain.event;

/** Versioned fact emitted by the payment saga, not a command to move money. */
public record PaymentStatusChanged(
    String paymentOrderId,
    long sagaVersion,
    String sagaState,
    String status,
    String ledgerHoldId,
    String ledgerTxnId) {}
