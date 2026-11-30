package com.miniecommerce.order.app.port.outbound;

import com.miniecommerce.order.domain.event.OrderPlacedEvent;

/** Appends messages to the local transactional outbox; does not contact Kafka. */
public interface PublishOrderEventPort {

    void publishOrderCreated(OrderPlacedEvent event);
}
