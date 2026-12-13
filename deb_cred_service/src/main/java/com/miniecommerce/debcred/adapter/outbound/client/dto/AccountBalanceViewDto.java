package com.miniecommerce.debcred.adapter.outbound.client.dto;

import java.time.Instant;

/**
 * Mirrors auth_service's internal AccountBalanceView payload.
 */
public record AccountBalanceViewDto(
        Long accountId,
        long balance,
        long heldAmount,
        String currency,
        Long version,
        Instant updatedAt) {
}
