package com.miniecommerce.auth.app.port.outbound.persistence;

import java.util.UUID;

public interface LedgerTransactionPort {
    void recordEntry(
            UUID transactionId,
            Long accountId,
            String direction,
            long amount,
            String currency,
            long balanceAfter,
            String type,
            String idempotencyKey,
            String referenceId);
}
