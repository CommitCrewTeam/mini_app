package com.miniecommerce.partner.dto;

/** Payload posted back to the payment worker after the simulated delay. */
public record PartnerCallback(
    String orderId, String operation, String result, String referenceId) {}
