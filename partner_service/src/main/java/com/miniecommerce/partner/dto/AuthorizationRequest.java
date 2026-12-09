package com.miniecommerce.partner.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Worker asks the fake card network to authorize a payment.
 *
 * <p>{@code decline} exists only to exercise the failure branch locally.
 */
public record AuthorizationRequest(
    @NotBlank @Size(max = 64) String orderId,
    @Positive long amount,
    @Pattern(regexp = "[A-Z]{3}") @NotBlank String currency,
    @NotBlank String callbackUrl,
    boolean decline,
    @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<String> sagaStepFail) {
  public AuthorizationRequest { sagaStepFail = sagaStepFail == null ? List.of() : List.copyOf(sagaStepFail); }
  public AuthorizationRequest(
    String orderId,
    long amount,
    String currency,
    String callbackUrl,
    boolean decline) {
    this(orderId, amount, currency, callbackUrl, decline, List.of());
  }
}
