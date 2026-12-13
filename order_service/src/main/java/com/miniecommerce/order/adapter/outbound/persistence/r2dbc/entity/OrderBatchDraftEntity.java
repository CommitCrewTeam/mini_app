package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity;

import java.time.OffsetDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("order_batch_draft")
public record OrderBatchDraftEntity(@Id Long id,
        Long batchId,
        long rowNumber,
        Long accountId,
        String productId,
        int quantity,
        long unitPrice,
        long shippingFee,
        Long orderId,
        String status,
        String error,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        String[] sagaStepFail) {
}
