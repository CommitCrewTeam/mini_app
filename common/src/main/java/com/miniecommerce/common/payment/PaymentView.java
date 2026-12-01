package com.miniecommerce.common.payment;
public record PaymentView(String id, PaymentStatus status, String ledgerHoldId, String ledgerTxnId) {}
