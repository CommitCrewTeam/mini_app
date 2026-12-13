package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.messaging.inbox.InboxPort;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderInboxPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class PaymentInboxAdapter implements PaymentOrderInboxPort {
    private final InboxReactiveRepository repository;

    public PaymentInboxAdapter(InboxReactiveRepository repository) {
        this.repository = repository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Mono<Boolean> insertIfAbsent(String consumer, Long eventId) {
        return InboxPort.validate(consumer, eventId)
                .flatMap(id -> repository.insertIfAbsent(consumer, id));
    }
}
