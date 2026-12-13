package com.miniecommerce.paymentorder.domain;

public record PaymentMethod(Long id,
        String code,
        String name,
        boolean active) {
}
