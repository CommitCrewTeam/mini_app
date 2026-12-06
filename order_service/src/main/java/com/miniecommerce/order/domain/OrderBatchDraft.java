package com.miniecommerce.order.domain;

import com.miniecommerce.order.domain.enums.OrderBatchDraftStatus;
import java.time.OffsetDateTime;

/**
 * One CSV row. Each row becomes exactly one single-item order when the batch is approved.
 */
public record OrderBatchDraft(
        Long id,
        Long batchId,
        long rowNumber,
        String accountId,
        String productId,
        int quantity,
        long unitPrice,
        long shippingFee,
        String orderId,
        OrderBatchDraftStatus status,
        String error,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
