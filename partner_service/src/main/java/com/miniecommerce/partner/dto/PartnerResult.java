package com.miniecommerce.partner.dto;

import com.miniecommerce.partner.domain.PartnerAction;

/**
 * One result for every partner call: payment and shipping share the same shape.
 */
public record PartnerResult(
        String partner,
        PartnerAction action,
        String status,
        String referenceId,
        String trackingCode,
        long fee,
        int estimatedDays,
        String message) {
}
