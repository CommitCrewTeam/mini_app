package com.miniecommerce.debcredworker.domain.event;

/**
 * Worker's own mirror of the coordinator's BalanceUpdateCommand. {@code entryId} is the stable
 * business key: the local attempt and auth_service's operation key both derive from it.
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

    public boolean isValid() {
        return importId != null && importId > 0
                && entryId != null && entryId > 0
                && accountId != null
                && direction != null && !direction.isBlank()
                && amount > 0
                && currency != null && !currency.isBlank()
                && schemaVersion == 1
                && messageId != null && !messageId.isBlank();
    }
}
