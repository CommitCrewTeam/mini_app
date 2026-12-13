package com.miniecommerce.partner.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.miniecommerce.partner.domain.PartnerAction;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.Locale;

/**
 * One body for every partner call.
 *
 * <p>Callers can forward their whole order message. Fields a partner does not need are simply
 * ignored, and {@code action} tells the service whether this is a payment or shipping operation.
 */
public record PartnerRequest(
        @NotNull PartnerAction action,
        String partner,
        @NotBlank String orderId,
        Long customerId,
        Long sourceAccountId,
        long amount,
        String currency,
        String callbackUrl,
        boolean forceFail,
        String shippingMethodCode,
        String receiverName,
        String receiverPhone,
        String address,
        long weightGram,
        long codAmount,
        String trackingCode,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<String> sagaStepFail) {

    public PartnerRequest {
        partner = normalize(partner);
        shippingMethodCode = normalize(shippingMethodCode);
        currency = currency == null || currency.isBlank() ? "VND" : currency.trim().toUpperCase(Locale.ROOT);
        sagaStepFail = sagaStepFail == null ? List.of() : List.copyOf(sagaStepFail);
    }

    private static String normalize(String value) {
        return value == null || value.isBlank() ? null : value.trim().toUpperCase(Locale.ROOT);
    }
}
