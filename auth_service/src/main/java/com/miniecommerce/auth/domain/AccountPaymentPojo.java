package com.miniecommerce.auth.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import java.time.Instant;
import java.util.List;

import com.miniecommerce.common.domain.SagaStepFail;

/**
 * Shared data carriers for the account/ledger payment flow.
 */
public final class AccountPaymentPojo {
    private AccountPaymentPojo() {
    }

    public record AccountCommand(
            String messageId,
            String operationKey,
            String holdId,
            String referenceId,
            String action,
            Long sourceAccount,
            Long settlementAccount,
            long amount,
            String currency,
            int schemaVersion,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
        public AccountCommand {
            sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        }

        public AccountCommand(
                String messageId, String operationKey, String holdId,
                String referenceId, String action, Long sourceAccount, Long settlementAccount,
                long amount, String currency, int schemaVersion) {
            this(messageId, operationKey, holdId, referenceId, action, sourceAccount, settlementAccount, amount, currency, schemaVersion, List.of());
        }


        public void validate() {
            if (schemaVersion != 1 || messageId == null || messageId.isBlank() || messageId.length() > 64
                    || holdId == null || holdId.isBlank() || holdId.length() > 64
                    || referenceId == null || referenceId.isBlank() || referenceId.length() > 64
                    || !java.util.Set.of("HOLD", "POST", "RELEASE").contains(action == null ? "" : action)
                    || !(referenceId + ":" + action.toLowerCase(java.util.Locale.ROOT)).equals(operationKey)
                    || sourceAccount == null || settlementAccount == null
                    || sourceAccount <= 0 || settlementAccount <= 0 || sourceAccount.equals(settlementAccount)
                    || amount <= 0 || currency == null || !currency.matches("[A-Z]{3}")) {
                throw new IllegalArgumentException("Invalid account command");
            }
        }

        // Excludes transport ID so a redelivered business operation is still idempotent.
        public String fingerprint() {
            return holdId + "|" + referenceId + "|" + action + "|" + sourceAccount + "|"
                    + settlementAccount + "|" + amount + "|" + currency
                    + (sagaStepFail.isEmpty() ? "" : "|" + sagaStepFail);
        }
    }

    public record AccountReply(
            String messageId,
            String commandId,
            String operationKey,
            String holdId,
            String action,
            boolean succeeded,
            String failureCode,
            Long sourceBalance,
            Long settlementBalance,
            int schemaVersion,
            AccountCommand command,
            String ledgerTxnId) {
    }

    /**
     * Single-account debit/credit from deb_cred_worker_service; no hold flow, hits account_balance.
     */
    public record AccountAdjustmentCommand(
            String messageId,
            String operationKey,
            Long accountId,
            String direction,
            long amount,
            String currency,
            int schemaVersion) {

        public void validate() {
            if (schemaVersion != 1
                    || messageId == null || messageId.isBlank()
                    || operationKey == null || operationKey.isBlank() || operationKey.length() > 100
                    || accountId == null || accountId <= 0
                    || !java.util.Set.of("DEBIT", "CREDIT").contains(direction == null ? "" : direction)
                    || amount <= 0
                    || currency == null || !currency.matches("[A-Z]{3}")) {
                throw new IllegalArgumentException("Invalid account adjustment command");
            }
        }
    }

    public record AccountAdjustmentReply(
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

    /**
     * Read-only balance snapshot returned by the internal query endpoint.
     */
    public record AccountBalanceView(
            Long accountId,
            long balance,
            long heldAmount,
            String currency,
            Long version,
            Instant updatedAt) {
    }
}
