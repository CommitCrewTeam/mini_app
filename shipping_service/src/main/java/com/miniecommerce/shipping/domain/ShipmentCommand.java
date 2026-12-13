package com.miniecommerce.shipping.domain;

public record ShipmentCommand(Long orderId,
        Long customerId,
        String shippingMethodCode) {
}
