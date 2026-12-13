package com.miniecommerce.debcredworker.adapter.outbound.client.dto;

/**
 * Mirrors auth_service's internal AccountAdjustmentCommand.
 */
public record AdjustmentCommandDto(
        String messageId,
        String operationKey,
        Long accountId,
        String direction,
        long amount,
        String currency,
        int schemaVersion) {
}
