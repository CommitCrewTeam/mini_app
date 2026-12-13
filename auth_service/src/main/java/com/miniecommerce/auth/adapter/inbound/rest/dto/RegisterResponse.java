package com.miniecommerce.auth.adapter.inbound.rest.dto;


public record RegisterResponse(Long id,
        String username,
        boolean active) {
}
