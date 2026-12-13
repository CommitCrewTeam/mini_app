package com.miniecommerce.partner.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.List;

/**
 * Payload posted back to the payment worker after the simulated delay.
 */
public record PartnerCallback(
        String orderId,
        String operation,
        String result,
        String referenceId,
        String partner,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<String> sagaStepFail) {
    public PartnerCallback {
        sagaStepFail = sagaStepFail == null ? List.of() : List.copyOf(sagaStepFail);
    }

    public PartnerCallback(String orderId, String operation, String result, String referenceId) {
        this(orderId, operation, result, referenceId, null, List.of());
    }

    public PartnerCallback(
            String orderId,
            String operation,
            String result,
            String referenceId,
            List<String> sagaStepFail) {
        this(orderId, operation, result, referenceId, null, sagaStepFail);
    }
}
