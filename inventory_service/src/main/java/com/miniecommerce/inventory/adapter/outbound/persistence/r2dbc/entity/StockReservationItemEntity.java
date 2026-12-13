package com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc.entity;

/**
 * Read model for the stock lines stored in a reservation.
 */
public record StockReservationItemEntity(String orderId,
        long phoneId,
        int quantity) {
}
