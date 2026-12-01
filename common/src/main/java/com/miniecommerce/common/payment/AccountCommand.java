package com.miniecommerce.common.payment;

import java.util.UUID;

public record AccountCommand(String messageId, String operationKey, String holdId,
        String referenceId, String action, UUID sourceAccount, UUID settlementAccount,
        long amount, String currency, int schemaVersion) {
    public void validate() {
        if (schemaVersion != 1 || messageId == null || messageId.isBlank() || messageId.length() > 64
                || holdId == null || holdId.isBlank() || holdId.length() > 64
                || referenceId == null || referenceId.isBlank() || referenceId.length() > 64
                || !java.util.Set.of("HOLD", "POST", "RELEASE").contains(action == null ? "" : action)
                || !(referenceId + ":" + action.toLowerCase(java.util.Locale.ROOT)).equals(operationKey)
                || sourceAccount == null || settlementAccount == null || sourceAccount.equals(settlementAccount)
                || amount <= 0 || currency == null || !currency.matches("[A-Z]{3}")) {
            throw new IllegalArgumentException("Invalid account command");
        }
    }

    // Excludes transport ID so a redelivered business operation is still idempotent.
    public String fingerprint() {
        return holdId + "|" + referenceId + "|" + action + "|" + sourceAccount + "|"
                + settlementAccount + "|" + amount + "|" + currency;
    }
}
