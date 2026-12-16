package com.miniecommerce.debcred.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Shared data carriers for the debit/credit balance-update workflow.
 */
public final class BalanceUpdatePojo {
    private BalanceUpdatePojo() {
    }

    public record BalanceUpdateDetail(
            BalanceUpdateImport header,
            List<BalanceUpdateEntry> content,
            int page,
            int size,
            long totalElements,
            long totalPages
    ) {
    }

    /**
     * WARNING rows are reported separately, and QUEUED rows are counted after approval.
     */
    public record BalanceUpdateStat(
            @JsonProperty("total_count") long totalCount,
            @JsonProperty("fail_count") long failCount,
            @JsonProperty("valid_count") long validCount,
            @JsonProperty("warning_count") long warningCount,
            @JsonProperty("queued_count") long queuedCount,
            BalanceUpdateImportStatus status,
            @JsonProperty("upload_file_name") String uploadFileName
    ) {
    }

    public record BalanceUpdateApprovalSummary(
            long totalEntries,
            long validEntries,
            long warningEntries,
            long invalidEntries,
            long queuedEntries,
            long pendingEntries
    ) {
    }

    /**
     * Outcome of an approve call. Expected rejections (warnings not confirmed, validation failed)
     * are returned here instead of thrown so the status/count updates still commit; the REST
     * adapter turns them into 409 responses.
     */
    public record BalanceUpdateApprovalResult(
            Long importId,
            boolean applied,
            boolean requiresWarningConfirmation,
            boolean validationFailed,
            long warningCount,
            long queuedCount,
            String message
    ) {
    }

    /**
     * Outcome of the single UPDATE that finishes approval: status/error written plus the entry
     * counts the decision was based on, so callers do not read the entries again.
     */
    public record BalanceUpdateApprovalOutcome(
            BalanceUpdateImportStatus status,
            String error,
            long invalidCount,
            long warningCount,
            long pendingCount,
            long processedCount
    ) {
    }

    /**
     * One row of the balance-update import list.
     */
    public record BalanceUpdateListItem(
            Long id,
            String uploadFileName,
            BalanceUpdateImportStatus status,
            Long version,
            long totalCount,
            long validCount,
            long warningCount,
            long invalidCount,
            String error,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt
    ) {
    }

    /**
     * Page of balance-update imports returned by the list endpoint.
     */
    public record BalanceUpdatePage(
            List<BalanceUpdateListItem> content,
            int page,
            int size,
            long totalElements,
            int totalPages
    ) {

        public static BalanceUpdatePage of(List<BalanceUpdateListItem> content, int page, int size,
                                           long totalElements) {
            int totalPages = (int) Math.ceil((double) totalElements / size);
            return new BalanceUpdatePage(content, page, size, totalElements, totalPages);
        }
    }

    /**
     * Read-only view of the authoritative account_balance row owned by auth_service.
     */
    public record AccountBalanceSnapshot(
            Long accountId,
            long balance,
            long heldAmount,
            String currency,
            Long version,
            Instant updatedAt
    ) {
    }

    /**
     * Raw CSV row; parsing/validation happens in the domain entry factory.
     */
    public record BalanceUpdateSourceRow(
            long rowNumber,
            String accountId,
            String direction,
            String amount,
            String currency,
            String parseError,
            boolean blankLine
    ) {
    }
}
