package com.miniecommerce.shipping.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingInboxEntity;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingInboxId;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingInboxJpaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

@Component
public class CreateShipmentCommandListener {

    private static final Logger log = LoggerFactory.getLogger(CreateShipmentCommandListener.class);
    private static final String CONSUMER_NAME = "shipping.create_shipment.command";

    private final ShippingInboxJpaRepository inboxRepository;
    private final ObjectMapper objectMapper;

    public CreateShipmentCommandListener(ShippingInboxJpaRepository inboxRepository, ObjectMapper objectMapper) {
        this.inboxRepository = inboxRepository;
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
            long eventId = node.has("orderId") ? node.get("orderId").asLong() : node.path("eventId").asLong(0L);
            if (eventId == 0L) {
                log.warn("Received create shipment command without valid eventId/orderId: {}", payload);
                return;
            }
            ShippingInboxId id = new ShippingInboxId(CONSUMER_NAME, eventId);
            if (inboxRepository.existsById(id)) {
                log.info("Duplicate message ignored for consumer={}, eventId={}", CONSUMER_NAME, eventId);
                return;
            }
            ShippingInboxEntity inbox = new ShippingInboxEntity();
            inbox.consumer = CONSUMER_NAME;
            inbox.eventId = eventId;
            inbox.processedAt = OffsetDateTime.now();
            inboxRepository.save(inbox);
            log.info("Processed create shipment command for orderId/eventId={}", eventId);
            // TODO: create shipment record + append outbox event shipping.shipment_result.reply.order
        } catch (Exception e) {
            log.error("Failed to process create shipment command: {}", payload, e);
            throw new RuntimeException(e);
        }
    }
}
