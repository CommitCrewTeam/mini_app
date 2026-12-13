package com.miniecommerce.order.adapter.outbound.client.dto;

import java.util.Map;

public record PhoneDto(Long id,
        String name,
        Map<String, Object> detail,
        boolean active,
        int stock) {
}
