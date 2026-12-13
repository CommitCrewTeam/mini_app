package com.miniecommerce.shipping.adapter.outbound.rest;

import com.miniecommerce.shipping.adapter.outbound.rest.dto.PartnerShippingDtos.CreateShipment;
import com.miniecommerce.shipping.adapter.outbound.rest.dto.PartnerShippingDtos.PartnerShipment;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * Gọi endpoint chung của partner_service để tạo shipment; gửi nguyên order message.
 */
@Component
public class PartnerShippingClient {
    private final RestClient client;
    private final String partnerCode;

    public PartnerShippingClient(
            RestClient.Builder builder,
            @Value("${app.partner.url:http://localhost:6016}") String url,
            @Value("${app.partner.shipping-code:GHN}") String partnerCode) {
        this.client = builder.baseUrl(url).build();
        this.partnerCode = partnerCode;
    }

    /**
     * Returns the tracking code the partner assigned, or null when the reply has none.
     */
    public String createTrackingCode(Long orderId, Long customerId, String shippingMethodCode) {
        PartnerShipment reply =
                client
                        .post()
                        .uri("/api/v1/partner")
                        .body(
                                new CreateShipment(
                                        partnerCode,
                                        "CREATE",
                                        String.valueOf(orderId),
                                        customerId,
                                        shippingMethodCode))
                        .retrieve()
                        .body(PartnerShipment.class);
        return reply == null ? null : reply.trackingCode();
    }
}
