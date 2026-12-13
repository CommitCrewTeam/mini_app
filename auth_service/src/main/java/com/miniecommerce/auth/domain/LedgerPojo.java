package com.miniecommerce.auth.domain;

/**
 * Shared ledger snapshots exchanged between the application and persistence adapters.
 */
public final class LedgerPojo {
    private LedgerPojo() {
    }

    public record BalanceSnapshot(Long accountId,
            String currency,
            long balance,
            long heldAmount) {
    }

    public record HoldSnapshot(
            String id,
            String referenceId,
            Long accountId,
            Long settlementAccount,
            long amount,
            String currency,
            String status) {
    }
}
