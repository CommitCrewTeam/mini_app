package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.messaging.inbox.InboxPort;
import com.miniecommerce.order.app.port.outbound.persistence.OrderInboxPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class OrderInboxAdapter implements OrderInboxPort {
    private final OrderInboxReactiveRepository repository;

    public OrderInboxAdapter(OrderInboxReactiveRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Mono<Boolean> insertIfAbsent(String consumer, Long eventId) {
        return InboxPort.validate(consumer, eventId)
                .flatMap(id -> repository.insertIfAbsent(consumer, id));
    }
}
