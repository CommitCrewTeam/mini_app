package com.miniecommerce.order.app.port.outbound.messaging;

import com.miniecommerce.order.domain.OrderFlowPojo.ShipmentCommand;
import reactor.core.publisher.Mono;

/**
 * Appends the create-shipment command to the local transactional outbox.
 */
public interface PublishShipmentCommandPort {
    Mono<Void> publish(ShipmentCommand command);
}
