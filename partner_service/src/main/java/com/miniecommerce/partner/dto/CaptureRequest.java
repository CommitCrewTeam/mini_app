package com.miniecommerce.partner.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * Worker asks the fake card network to capture an authorized payment.
 *
 * <p>{@code fail} exists only to exercise the failure branch locally.
 */
public record CaptureRequest(
    @NotBlank @Size(max = 64) String orderId,
    @Positive long amount,
    @Pattern(regexp = "[A-Z]{3}") @NotBlank String currency,
    @NotBlank String callbackUrl,
    boolean fail) {}
