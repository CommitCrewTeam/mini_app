package com.miniecommerce.order.domain;

public enum OrderStatus {
    PENDING,
    AWAITING_PAYMENT,
    PAYMENT_PROCESSING,
    CONFIRMED,
    CANCELLED
}
