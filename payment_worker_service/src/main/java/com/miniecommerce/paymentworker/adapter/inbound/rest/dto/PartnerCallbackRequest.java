package com.miniecommerce.paymentworker.adapter.inbound.rest.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * Result posted back by the partner for one asynchronous operation.
 */
public record PartnerCallbackRequest(
        @NotBlank String orderId,
        @NotBlank String operation,
        @NotBlank String result) {
}
