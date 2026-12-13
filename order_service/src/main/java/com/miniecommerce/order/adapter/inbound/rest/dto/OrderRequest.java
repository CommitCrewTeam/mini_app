package com.miniecommerce.order.adapter.inbound.rest.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import com.miniecommerce.common.domain.SagaStepFail;
import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.util.List;

/**
 * accountId is the auth account selected for this order's payment.
 */
public record OrderRequest(
        @JsonAlias({"account_id", "customerId"}) @NotNull @Positive Long accountId,
        @PositiveOrZero long shippingFee,
        @NotEmpty List<@NotNull @Valid OrderItemRequest> items,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
    public OrderRequest {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public OrderRequest(
            Long accountId,
            long shippingFee,
            List<OrderItemRequest> items) {
        this(accountId, shippingFee, items, List.of());
    }

    public record OrderItemRequest(@NotBlank String productId,
            @Positive int quantity,
            @PositiveOrZero long unitPrice) {
    }
}
