package com.miniecommerce.shipping.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.shipping.app.port.outbound.persistence.ShippingInboxPort;
import com.miniecommerce.shipping.app.service.ShipmentCommandService;
import com.miniecommerce.shipping.domain.ShipmentCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

/**
 * Consumes order.create_shipment.command.shipping. One shipment per order, then one reply in the
 * shipping outbox. Deduplication uses the order id.
 */
@Component
public class CreateShipmentCommandListener {

    private static final Logger log = LoggerFactory.getLogger(CreateShipmentCommandListener.class);
    private static final String CONSUMER_NAME = "shipping.create_shipment.command";

    private final ShippingInboxPort inbox;
    private final ShipmentCommandService shipmentCommandService;
    private final ObjectMapper objectMapper;

    public CreateShipmentCommandListener(ShippingInboxPort inbox,
                                         ShipmentCommandService shipmentCommandService,
                                         ObjectMapper objectMapper) {
        this.inbox = inbox;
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
            ShipmentCommand command = objectMapper.readValue(payload, ShipmentCommand.class);
            if (command.orderId() == null || command.orderId() <= 0) {
                log.warn("Received create shipment command without valid orderId: {}", payload);
                return;
            }
            inbox.insertIfAbsent(CONSUMER_NAME, command.orderId())
                    .flatMap(first -> first
                            ? Mono.fromCallable(() -> shipmentCommandService.createShipment(
                                    command.orderId(), command.customerId(), command.shippingMethodCode()))
                            : Mono.empty())
                    .doOnNext(result -> log.info("Created shipment shipmentId={} for orderId={} shippingSagaState={}",
                            result.shipmentId(), command.orderId(), result.shippingSagaState()))
                    .block();
        } catch (Exception e) {
            log.error("Failed to process create shipment command: {}", payload, e);
            throw new RuntimeException(e);
        }
    }
}
