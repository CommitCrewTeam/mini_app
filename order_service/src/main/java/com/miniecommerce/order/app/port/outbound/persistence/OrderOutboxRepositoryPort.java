package com.miniecommerce.order.app.port.outbound.persistence;

import com.miniecommerce.common.messaging.outbox.OutboxRelayPort;
import com.miniecommerce.order.domain.OrderOutboxMessage;
import reactor.core.publisher.Mono;

public interface OrderOutboxRepositoryPort extends OutboxRelayPort {
    Mono<Void> append(OrderOutboxMessage message);
}
