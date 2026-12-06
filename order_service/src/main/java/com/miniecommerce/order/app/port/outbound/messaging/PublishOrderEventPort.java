package com.miniecommerce.order.app.port.outbound.messaging;

import com.miniecommerce.order.domain.event.OrderPlacedEvent;

/** Appends messages to the local transactional outbox; does not contact Kafka. */
public interface PublishOrderEventPort {

    reactor.core.publisher.Mono<Void> publishOrderCreated(OrderPlacedEvent event);
}
