package com.miniecommerce.order.domain;

import com.miniecommerce.order.domain.enums.OrderBatchImportStatus;

import java.time.OffsetDateTime;
import java.util.List;

public final class OrderBatchPojo {
    private OrderBatchPojo() {
    }

    public record OrderBatchImportDetail(
            OrderBatchImport header,
            List<OrderBatchDraft> records,
            int page,
            int size,
            long totalElements,
            long totalPages) {
    }

    public record OrderBatchImportListItem(
            Long id,
            String name,
            OrderBatchImportStatus status,
            String error,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
    }

    public record OrderBatchImportPage(
            List<OrderBatchImportListItem> content,
            int page,
            int size,
            long totalElements,
            int totalPages) {

        public static OrderBatchImportPage of(List<OrderBatchImportListItem> content, int page,
                                              int size, long totalElements) {
            int totalPages = (int) Math.ceil((double) totalElements / size);
            return new OrderBatchImportPage(content, page, size, totalElements, totalPages);
        }
    }

    /**
     * Number of PENDING orders of an import that were accepted for a manual execute run.
     */
    public record OrderBatchExecuteResult(Long importId,
            int pendingOrders) {
    }
}
