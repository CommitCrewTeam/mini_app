package com.miniecommerce.order.domain;

public record ShippingOption(String code,
        String name,
        long baseFee) {
}