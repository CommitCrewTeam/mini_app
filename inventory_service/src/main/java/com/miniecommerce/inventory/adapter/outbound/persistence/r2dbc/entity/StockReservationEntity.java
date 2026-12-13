package com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("stock_reservation")
public record StockReservationEntity(
        @Id String orderId,
        String messageId,
        String fingerprint,
        String status) {
}
