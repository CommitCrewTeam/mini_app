package com.miniecommerce.order.adapter.outbound.client.dto;

/**
 * Response of inventory_service's synchronous stock reservation endpoint.
 */
public record StockReservationResponse(String status) {
}
