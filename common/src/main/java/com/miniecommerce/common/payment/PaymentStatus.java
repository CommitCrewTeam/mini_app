package com.miniecommerce.common.payment;
public enum PaymentStatus {
    PENDING, HOLD_PENDING, PAYMENT_PENDING, PROCESSING, SENT, UNKNOWN,
    POST_PENDING, RELEASE_PENDING, SUCCEEDED, FAILED;
    public boolean terminal() { return this == SUCCEEDED || this == FAILED; }
}
