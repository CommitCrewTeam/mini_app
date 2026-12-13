package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity;

import java.time.LocalDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Row of {@code orders}; batchId is null for orders created through normal checkout.
 */
@Table("orders")
public record OrderEntity(@Id Long id,
        Long customerId,
        String status,
        long shippingFee,
        long totalAmount,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String[] sagaStepFail,
        String error,
        Long batchId,
        String idempotencyKey) {
}
