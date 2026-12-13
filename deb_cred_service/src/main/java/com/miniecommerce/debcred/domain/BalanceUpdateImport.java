package com.miniecommerce.debcred.domain;

import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;

import java.time.OffsetDateTime;

public class BalanceUpdateImport {

    private Long id;
    private String uploadFileName;
    private BalanceUpdateImportStatus status;
    private String error;
    private Long version;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public BalanceUpdateImport() {
    }

    public BalanceUpdateImport(Long id, String uploadFileName, BalanceUpdateImportStatus status,
                               String error, Long version, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
        this.id = id;
        this.uploadFileName = uploadFileName;
        this.status = status;
        this.error = error;
        this.version = version;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static BalanceUpdateImport uploading(String uploadFileName) {
        OffsetDateTime now = OffsetDateTime.now();
        return new BalanceUpdateImport(null, uploadFileName, BalanceUpdateImportStatus.UPLOAD_IN_PROGRESS,
                null, null, now, now);
    }

    /**
     * A finished validation pass needs at least one entry, no INVALID entries,
     * no rows left PENDING_VALIDATION, and no other leftovers.
     */
    public static boolean isValidationValid(BalanceUpdateApprovalSummary summary) {
        return summary.totalEntries() > 0
                && summary.invalidEntries() == 0
                && summary.pendingEntries() == 0
                && summary.totalEntries() == summary.validEntries() + summary.warningEntries();
    }

    /**
     * WARNING entries need explicit user acceptance before their commands are queued.
     */

    public void markApprovalStarted() {
        this.status = BalanceUpdateImportStatus.APPROVE_IN_PROGRESS;
    }

    public void markApprovalSucceeded() {
        this.status = BalanceUpdateImportStatus.APPROVE_SUCCEEDED;
        this.error = null;
    }

    public void markApprovalValidationFailed(String error) {
        this.status = BalanceUpdateImportStatus.APPROVE_VALIDATION_FAILED;
        this.error = error;
    }

    /**
     * Returns the import to a retryable state when the user has not confirmed warnings yet.
     */
    public void markWarningsUnconfirmed(String error) {
        this.status = BalanceUpdateImportStatus.VALIDATE_SUCCEEDED;
        this.error = error;
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUploadFileName() {
        return uploadFileName;
    }

    public void setUploadFileName(String uploadFileName) {
        this.uploadFileName = uploadFileName;
    }

    public BalanceUpdateImportStatus getStatus() {
        return status;
    }

    public void setStatus(BalanceUpdateImportStatus status) {
        this.status = status;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public Long getVersion() {
        return version;
    }

    public void setVersion(Long version) {
        this.version = version;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}
