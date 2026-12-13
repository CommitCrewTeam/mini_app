package com.miniecommerce.auth.adapter.inbound.rest.dto;


public record LoginResponse(
        String accessToken,
        String tokenType,
        Long userId,
        String username,
        String refreshToken) {
}
