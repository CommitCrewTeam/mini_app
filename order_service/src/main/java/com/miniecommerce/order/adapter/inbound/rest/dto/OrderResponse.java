package com.miniecommerce.order.adapter.inbound.rest.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.order.domain.OrderStatus;

import java.time.Instant;
import java.util.List;

public record OrderResponse(
        Long id,
        Long customerId,
        List<ItemResponse> items,
        long shippingFee,
        long totalAmount,
        OrderStatus status,
        Instant createdAt,
        Instant updatedAt,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail,
        String error) {
    public OrderResponse {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public OrderResponse(
            Long id,
            Long customerId,
            List<ItemResponse> items,
            long shippingFee,
            long totalAmount,
            OrderStatus status,
            Instant createdAt,
            Instant updatedAt) {
        this(id, customerId, items, shippingFee, totalAmount, status, createdAt, updatedAt, List.of(), null);
    }


    public record ItemResponse(String productId,
            int quantity,
            long unitPrice) {
    }
}