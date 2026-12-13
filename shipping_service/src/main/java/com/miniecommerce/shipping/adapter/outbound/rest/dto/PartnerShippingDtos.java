package com.miniecommerce.shipping.adapter.outbound.rest.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Payloads for the shared partner endpoint.
 */
public final class PartnerShippingDtos {
    private PartnerShippingDtos() {
    }

    /**
     * Body sent to POST /api/v1/partner.
     */
    public record CreateShipment(
            String partner,
            String action,
            String orderId,
            Long customerId,
            String shippingMethodCode) {
    }

    /**
     * Partner reply; the shipping flow only needs the tracking code.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PartnerShipment(
            String partner,
            String status,
            String trackingCode,
            long fee,
            int estimatedDays,
            String message) {
    }
}
