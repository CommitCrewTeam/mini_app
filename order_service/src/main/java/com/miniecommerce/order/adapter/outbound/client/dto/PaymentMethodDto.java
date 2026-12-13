package com.miniecommerce.order.adapter.outbound.client.dto;

public record PaymentMethodDto(Long id,
        String code,
        String name,
        boolean active) {
}
