package com.miniecommerce.debcredworker.domain;

import com.miniecommerce.debcredworker.domain.enums.AdjustmentStatus;
import com.miniecommerce.debcredworker.domain.enums.Direction;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Shared data carriers for the worker's adjustment view.
 */
public final class DebCredWorkerPojo {
    private DebCredWorkerPojo() {
    }

    /**
     * Result of one auth_service adjustment call, as consumed by the worker service.
     */
    public record AdjustmentOutcome(boolean succeeded,
            String failureCode,
            Long balanceAfter) {
    }

    public record AdjustmentAttemptView(
            Long entryId,
            Long importId,
            Long accountId,
            Direction direction,
            Long amount,
            String currency,
            AdjustmentStatus status,
            String failureCode,
            Long balanceAfter,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
    }

    public record AdjustmentAttemptPage(
            List<AdjustmentAttemptView> content,
            int page,
            int size,
            long totalElements,
            int totalPages) {

        public static AdjustmentAttemptPage of(List<AdjustmentAttemptView> content, int page, int size,
                                               long totalElements) {
            int totalPages = (int) Math.ceil((double) totalElements / size);
            return new AdjustmentAttemptPage(content, page, size, totalElements, totalPages);
        }
    }
}
