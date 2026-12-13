package com.miniecommerce.order.adapter.outbound.client.dto;

import java.math.BigDecimal;

public record ShippingMethodDto(Long id,
        String code,
        String name,
        BigDecimal baseFee,
        boolean active) {
}
