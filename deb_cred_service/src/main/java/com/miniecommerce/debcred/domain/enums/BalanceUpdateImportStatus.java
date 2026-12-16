package com.miniecommerce.debcred.domain.enums;

public enum BalanceUpdateImportStatus {
    /**
     * Upload row was accepted and is being parsed/validated.
     */
    UPLOAD_IN_PROGRESS,
    /**
     * Upload could not read balances or persist entries.
     */
    UPLOAD_FAILED,
    /**
     * Validation job is re-checking the uploaded entries.
     */
    VALIDATE_IN_PROGRESS,
    /**
     * Validation passed; the import is ready to approve.
     */
    VALIDATE_SUCCEEDED,
    /**
     * At least one entry is invalid; approval skips affected batches.
     */
    VALIDATE_FAILED,
    /**
     * Approval is validating live balance versions and queueing commands.
     */
    APPROVE_IN_PROGRESS,
    /**
     * Every eligible entry was queued; terminal state.
     */
    APPROVE_SUCCEEDED,
    /**
     * Approval failed unexpectedly.
     */
    APPROVE_FAILED,
    /**
     * Approval found invalid batches and queued no entries.
     */
    APPROVE_VALIDATION_FAILED
}
