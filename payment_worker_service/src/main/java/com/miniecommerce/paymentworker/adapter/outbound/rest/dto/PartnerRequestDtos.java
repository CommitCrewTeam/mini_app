package com.miniecommerce.paymentworker.adapter.outbound.rest.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/**
 * One request body for the single partner endpoint.
 */
public final class PartnerRequestDtos {
    private PartnerRequestDtos() {
    }

    public record Process(
            String partner,
            String action,
            String orderId,
            long amount,
            String currency,
            String callbackUrl,
            boolean forceFail,
            @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<String> sagaStepFail) {
    }
}
