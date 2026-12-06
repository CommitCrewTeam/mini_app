package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity;

import java.time.LocalDateTime;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("orders")
public record OrderEntity(@Id String id, String customerId, String status, long shippingFee,
                          long totalAmount, LocalDateTime createdAt, LocalDateTime updatedAt) {}
