package com.miniecommerce.order.domain;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.List;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.order.domain.enums.OrderBatchDraftStatus;

import java.time.OffsetDateTime;

/**
 * One CSV row. Each row becomes exactly one single-item order when the batch is approved.
 */
public record OrderBatchDraft(
        Long id,
        Long batchId,
        long rowNumber,
        Long accountId,
        String productId,
        int quantity,
        long unitPrice,
        long shippingFee,
        Long orderId,
        OrderBatchDraftStatus status,
        String error,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
    public OrderBatchDraft {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public OrderBatchDraft(
            Long id,
            Long batchId,
            long rowNumber,
            Long accountId,
            String productId,
            int quantity,
            long unitPrice,
            long shippingFee,
            Long orderId,
            OrderBatchDraftStatus status,
            String error,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {
        this(id, batchId, rowNumber, accountId, productId, quantity, unitPrice, shippingFee, orderId, status, error, createdAt, updatedAt, List.of());
    }

}
