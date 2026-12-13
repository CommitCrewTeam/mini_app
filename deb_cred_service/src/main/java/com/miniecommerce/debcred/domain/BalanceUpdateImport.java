package com.miniecommerce.debcred.domain;

import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import java.time.OffsetDateTime;

public class BalanceUpdateImport {

    private Long id;
    private String uploadFileName;
    private BalanceUpdateImportStatus status;
    private long totalCount;
    private long validCount;
    private long warningCount;
    private long invalidCount;
    private String error;
    private Long version;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public BalanceUpdateImport() {
    }

    public BalanceUpdateImport(Long id, String uploadFileName, BalanceUpdateImportStatus status,
            long totalCount, long validCount, long warningCount, long invalidCount, String error,
            Long version, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
        this.id = id;
        this.uploadFileName = uploadFileName;
        this.status = status;
        this.totalCount = totalCount;
        this.validCount = validCount;
        this.warningCount = warningCount;
        this.invalidCount = invalidCount;
        this.error = error;
        this.version = version;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static BalanceUpdateImport uploading(String uploadFileName) {
        OffsetDateTime now = OffsetDateTime.now();
        return new BalanceUpdateImport(null, uploadFileName, BalanceUpdateImportStatus.UPLOAD_IN_PROGRESS,
                0, 0, 0, 0, null, null, now, now);
    }

    /** After upload validation an import needs at least one entry and no INVALID entries. */
    public static boolean isValidationValid(long totalCount, long validCount, long warningCount,
            long invalidCount) {
        return totalCount > 0 && invalidCount == 0 && totalCount == validCount + warningCount;
    }

    /** WARNING entries need explicit user acceptance before their commands are queued. */
    public static boolean isRequiresWarningConfirmation(BalanceUpdateApprovalSummary summary) {
        return summary.warningEntries() > 0;
    }

    /**
     * Applies the upload outcome. Counts are stored on the header so the list/stat views stay
     * stable even after entries become QUEUED during approval.
     */
    public void applyUploadResult(long totalCount, long validCount, long warningCount, long invalidCount,
            String error) {
        this.totalCount = totalCount;
        this.validCount = validCount;
        this.warningCount = warningCount;
        this.invalidCount = invalidCount;
        this.error = error;
        this.status = isValidationValid(totalCount, validCount, warningCount, invalidCount)
                ? BalanceUpdateImportStatus.VALIDATE_SUCCEEDED
                : BalanceUpdateImportStatus.VALIDATE_FAILED;
    }

    public void markUploadFailed(String error) {
        this.error = error;
        this.status = BalanceUpdateImportStatus.UPLOAD_FAILED;
    }

    public void markValidationFailed(String error) {
        this.error = error;
        this.status = BalanceUpdateImportStatus.VALIDATE_FAILED;
    }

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

    /** Returns the import to a retryable state when the user has not confirmed warnings yet. */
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

    public long getTotalCount() {
        return totalCount;
    }

    public void setTotalCount(long totalCount) {
        this.totalCount = totalCount;
    }

    public long getValidCount() {
        return validCount;
    }

    public void setValidCount(long validCount) {
        this.validCount = validCount;
    }

    public long getWarningCount() {
        return warningCount;
    }

    public void setWarningCount(long warningCount) {
        this.warningCount = warningCount;
    }

    public long getInvalidCount() {
        return invalidCount;
    }

    public void setInvalidCount(long invalidCount) {
        this.invalidCount = invalidCount;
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
