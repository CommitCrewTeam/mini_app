package com.miniecommerce.shipping.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingInboxEntity;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingInboxId;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingInboxJpaRepository;
import com.miniecommerce.shipping.app.service.ShipmentCommandService;
import com.miniecommerce.shipping.domain.event.ShipmentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/**
 * Consumes order.create_shipment.command.shipping. One shipment per order, then one reply in the
 * shipping outbox. Deduplication uses the order id.
 */
@Component
public class CreateShipmentCommandListener {

    private static final Logger log = LoggerFactory.getLogger(CreateShipmentCommandListener.class);
    private static final String CONSUMER_NAME = "shipping.create_shipment.command";

    private final ShippingInboxJpaRepository inboxRepository;
    private final ShipmentCommandService shipmentCommandService;
    private final ObjectMapper objectMapper;

    public CreateShipmentCommandListener(ShippingInboxJpaRepository inboxRepository,
                                         ShipmentCommandService shipmentCommandService,
                                         ObjectMapper objectMapper) {
        this.inboxRepository = inboxRepository;
        this.shipmentCommandService = shipmentCommandService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
            topics = "${app.kafka.topics.create-shipment-command}",
            groupId = "${spring.kafka.consumer.group-id}"
    )
    @Transactional
    public void onMessage(String payload) {
        try {
            JsonNode node = objectMapper.readTree(payload);
            long orderId = node.path("orderId").asLong(0L);
            if (orderId == 0L) {
                log.warn("Received create shipment command without valid orderId: {}", payload);
                return;
            }
            ShippingInboxId id = new ShippingInboxId(CONSUMER_NAME, orderId);
            if (inboxRepository.existsById(id)) {
                log.info("Duplicate message ignored for consumer={}, orderId={}", CONSUMER_NAME, orderId);
                return;
            }

            Long customerId = node.hasNonNull("customerId") ? node.get("customerId").asLong() : null;
            ShipmentResult result =
                    shipmentCommandService.createShipment(orderId, customerId, shippingMethodCode(node));

            ShippingInboxEntity inbox = new ShippingInboxEntity();
            inbox.consumer = CONSUMER_NAME;
            inbox.eventId = orderId;
            inbox.processedAt = OffsetDateTime.now();
            inboxRepository.save(inbox);

            log.info("Created shipment shipmentId={} for orderId={} status={}",
                    result.shipmentId(), orderId, result.status());
        } catch (Exception e) {
            log.error("Failed to process create shipment command: {}", payload, e);
            throw new RuntimeException(e);
        }
    }

    private static String shippingMethodCode(JsonNode node) {
        JsonNode code = node.get("shippingMethodCode");
        return code == null || code.isNull() ? null : code.asText();
    }
}
