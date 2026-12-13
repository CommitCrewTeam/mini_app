package com.miniecommerce.order.domain.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.order.domain.OrderStatus;

import java.time.Instant;
import java.util.List;

public record OrderPlaced(
        String eventId,
        Long orderId,
        Long customerId,
        List<Item> items,
        long shippingFee,
        long totalAmount,
        OrderStatus status,
        Instant occurredAt,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
    public OrderPlaced {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public OrderPlaced(
            String eventId,
            Long orderId,
            Long customerId,
            List<Item> items,
            long shippingFee,
            long totalAmount,
            OrderStatus status,
            Instant occurredAt) {
        this(eventId, orderId, customerId, items, shippingFee, totalAmount, status, occurredAt, List.of());
    }


    public record Item(String productId,
            int quantity,
            long unitPrice) {
    }
}
