package com.miniecommerce.shipping.adapter.outbound.persistence;

import com.miniecommerce.common.messaging.inbox.InboxPort;
import com.miniecommerce.shipping.app.port.outbound.persistence.ShippingInboxPort;

import java.time.OffsetDateTime;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class ShippingInboxAdapter implements ShippingInboxPort {
    private final ShippingInboxJpaRepository repository;

    public ShippingInboxAdapter(ShippingInboxJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Mono<Boolean> insertIfAbsent(String consumer, Long eventId) {
        return InboxPort.validate(consumer, eventId)
                .flatMap(id -> Mono.fromCallable(() -> insertBlocking(consumer, id)));
    }

    private boolean insertBlocking(String consumer, Long eventId) {
        ShippingInboxId key = new ShippingInboxId(consumer, eventId);
        if (repository.existsById(key)) {
            return false;
        }
        ShippingInboxEntity inbox = new ShippingInboxEntity();
        inbox.consumer = consumer;
        inbox.eventId = eventId;
        inbox.processedAt = OffsetDateTime.now();
        repository.save(inbox);
        return true;
    }
}
