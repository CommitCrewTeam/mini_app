package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("order_items")
public record OrderItemEntity(@Id Long id,
        Long orderId,
        String productId,
        int quantity,
        long unitPrice) {
}
