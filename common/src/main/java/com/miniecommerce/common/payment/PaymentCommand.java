package com.miniecommerce.common.payment;

import jakarta.validation.constraints.*;
import java.util.UUID;

/** Stable order reference is the idempotency key at every hop; amounts are minor units. */
public record PaymentCommand(@NotBlank @Size(max = 64) String orderId,
        @NotNull UUID sourceAccount, @Positive long amount,
        @Pattern(regexp = "[A-Z]{3}") @NotNull String currency) {}
