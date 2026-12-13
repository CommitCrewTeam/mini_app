package com.miniecommerce.order.adapter.outbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.order.app.port.outbound.messaging.PublishOrderEventPort;
import com.miniecommerce.order.app.port.outbound.persistence.OrderOutboxRepositoryPort;
import com.miniecommerce.order.domain.OrderOutboxMessage;
import com.miniecommerce.order.domain.event.OrderPlaced;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class OrderOutboxAdapter implements PublishOrderEventPort {
    private final OrderOutboxRepositoryPort outbox;
    private final ObjectMapper mapper;
    private final String orderTopic;

    public OrderOutboxAdapter(
            OrderOutboxRepositoryPort outbox,
            ObjectMapper mapper,
            @Value("${app.kafka.topics.order-placed}") String orderTopic) {
        this.outbox = outbox;
        this.mapper = mapper;
        this.orderTopic = orderTopic;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Mono<Void> publishOrderCreated(OrderPlaced event) {
        return outbox.append(OrderOutboxMessage.of(mapper, event.eventId(), event.orderId().toString(),
                orderTopic, "OrderPlaced", event));
    }
}
