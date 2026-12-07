package com.miniecommerce.order.adapter.inbound.rest.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;

/** accountId is the auth account selected for this order's payment. */
public record OrderRequest(
        @JsonAlias({"account_id", "customerId"}) @NotNull @Positive Long accountId,
        @PositiveOrZero long shippingFee,
        @NotEmpty List<@NotNull @Valid OrderItemRequest> items) {
    public record OrderItemRequest(@NotBlank String productId, @Positive int quantity,
            @PositiveOrZero long unitPrice) {}
}
