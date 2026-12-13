package com.miniecommerce.debcred.domain.enums;

public enum BalanceUpdateEntryStatus {
    /**
     * Staged CSV row awaiting account validation.
     */
    PENDING_VALIDATION,
    /**
     * Row is valid and balance version matches the upload snapshot.
     */
    VALID,
    /**
     * Row is valid but the balance changed since upload, or matched with drift.
     */
    WARNING,
    /**
     * Row is malformed, refers to a missing account, or has a currency mismatch.
     */
    INVALID,
    /**
     * Row was approved; worker picks it up by DB polling or Kafka, depending on app.worker.mode.
     */
    QUEUED,
    /**
     * Worker applied the debit/credit on account_service.
     */
    APPLIED,
    /**
     * Worker got a business rejection from account_service (missing account, insufficient funds).
     */
    REJECTED
}
