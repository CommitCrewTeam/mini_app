package com.miniecommerce.debcredworker.adapter.outbound.client.dto;

/**
 * Mirrors auth_service's internal AccountAdjustmentReply.
 */
public record AdjustmentReplyDto(
        String messageId,
        String commandId,
        String operationKey,
        Long accountId,
        String direction,
        boolean succeeded,
        String failureCode,
        Long balanceAfter,
        String ledgerTxnId,
        int schemaVersion) {
}
