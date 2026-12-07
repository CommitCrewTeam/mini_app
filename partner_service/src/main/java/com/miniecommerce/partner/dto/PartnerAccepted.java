package com.miniecommerce.partner.dto;

/** Immediate acknowledgement returned before the simulated callback. */
public record PartnerAccepted(String referenceId, String status) {}
