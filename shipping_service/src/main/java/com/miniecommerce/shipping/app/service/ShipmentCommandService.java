package com.miniecommerce.shipping.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShipmentEntity;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShipmentJpaRepository;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingOutboxJpaEntity;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingOutboxJpaRepository;
import com.miniecommerce.shipping.adapter.outbound.rest.PartnerShippingClient;
import com.miniecommerce.shipping.domain.event.ShipmentResolved;

import java.time.OffsetDateTime;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Handles the create-shipment command from order_service: one shipment per order, then one reply
 * in the outbox.
 */
@Service
public class ShipmentCommandService {

    private static final String SHIPMENT_STATUS_PENDING = "PENDING";

    private final ShipmentJpaRepository shipments;
    private final ShippingOutboxJpaRepository outbox;
    private final PartnerShippingClient partnerClient;
    private final ObjectMapper objectMapper;
    private final String resultTopic;

    public ShipmentCommandService(
            ShipmentJpaRepository shipments,
            ShippingOutboxJpaRepository outbox,
            PartnerShippingClient partnerClient,
            ObjectMapper objectMapper,
            @Value("${app.kafka.topics.shipment-result-reply}") String resultTopic) {
        this.shipments = shipments;
        this.outbox = outbox;
        this.partnerClient = partnerClient;
        this.objectMapper = objectMapper;
        this.resultTopic = resultTopic;
    }

    /**
     * Creates the shipment for the order or reuses the existing row, then appends the reply. The
     * reply id is derived from the order id, so a rerun writes one outbox row.
     */
    @Transactional
    public ShipmentResolved createShipment(Long orderId, Long customerId, String shippingMethodCode) {
        ShipmentEntity shipment =
                shipments
                        .findFirstByOrderIdOrderByIdAsc(orderId)
                        .orElseGet(() -> createShipmentRow(orderId, shippingMethodCode));

        // First run asks the fake partner for a tracking code; a retried command reuses it.
        if (shipment.trackingNumber == null) {
            String trackingCode = partnerClient.createTrackingCode(orderId, customerId, shippingMethodCode);
            if (trackingCode != null && !trackingCode.isBlank()) {
                shipment.trackingNumber = trackingCode;
                shipment.updatedAt = OffsetDateTime.now();
            }
        }

        ShipmentResolved result =
                new ShipmentResolved(
                        orderId,
                        shipment.id,
                        ShipmentResolved.CREATED,
                        shipment.trackingNumber,
                        shipment.shippingMethodCode);
        appendReply(result);
        return result;
    }

    private ShipmentEntity createShipmentRow(Long orderId, String shippingMethodCode) {
        ShipmentEntity shipment = new ShipmentEntity();
        shipment.orderId = orderId;
        shipment.status = SHIPMENT_STATUS_PENDING;
        shipment.shippingMethodCode = shippingMethodCode;
        shipment.createdAt = OffsetDateTime.now();
        shipment.updatedAt = shipment.createdAt;
        return shipments.save(shipment);
    }

    private void appendReply(ShipmentResolved result) {
        outbox.save(ShippingOutboxJpaEntity.pending(
                "place-order:" + result.orderId() + ":shipment-result",
                result.orderId().toString(),
                resultTopic,
                "ShipmentResolved",
                writePayload(result)));
    }

    private String writePayload(ShipmentResolved result) {
        try {
            return objectMapper.writeValueAsString(result);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot serialize ShipmentResolved", e);
        }
    }
}
