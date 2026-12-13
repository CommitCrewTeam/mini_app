package com.miniecommerce.order.app.command;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import com.miniecommerce.common.domain.SagaStepFail;

import java.util.List;

/**
 * Input of {@code order.create}. The optional idempotency key comes from the
 * {@code Idempotency-Key} header: one order is created per key, and a replay with the same key
 * returns the existing order instead of placing a second one.
 */
public record CreateOrderCommand(Long customerId,
        long shippingFee,
        List<Item> items,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail,
        String idempotencyKey) {
    public CreateOrderCommand {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public CreateOrderCommand(Long customerId, long shippingFee, List<Item> items) {
        this(customerId, shippingFee, items, List.of(), null);
    }

    public CreateOrderCommand(Long customerId, long shippingFee, List<Item> items,
                              List<SagaStepFail> sagaStepFail) {
        this(customerId, shippingFee, items, sagaStepFail, null);
    }


    public record Item(String productId,
            int quantity,
            long unitPrice) {
    }
}
