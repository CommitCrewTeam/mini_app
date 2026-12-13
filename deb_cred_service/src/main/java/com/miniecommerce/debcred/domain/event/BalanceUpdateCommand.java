package com.miniecommerce.debcred.domain.event;

/**
 * One debit/credit command emitted for the worker. {@code entryId} is the stable business key so a
 * redelivered execute command stays idempotent at the worker and auth_service.
 */
public record BalanceUpdateCommand(
        String messageId,
        Long importId,
        Long entryId,
        Long accountId,
        String direction,
        long amount,
        String currency,
        int schemaVersion) {

    public static BalanceUpdateCommand of(Long importId, Long entryId, Long accountId, String direction,
                                          long amount, String currency) {
        return new BalanceUpdateCommand(importId + ":" + entryId, importId, entryId, accountId, direction,
                amount, currency, 1);
    }
}
