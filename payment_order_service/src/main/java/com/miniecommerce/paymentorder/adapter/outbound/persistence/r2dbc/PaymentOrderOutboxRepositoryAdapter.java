package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.messaging.outbox.OutboxMessage;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper.PaymentOrderOutboxPersistenceMapper;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderOutboxRepositoryPort;
import com.miniecommerce.paymentorder.domain.PaymentOrderOutboxMessage;

import java.util.List;

import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
public class PaymentOrderOutboxRepositoryAdapter implements PaymentOrderOutboxRepositoryPort {
    private final PaymentOrderOutboxReactiveRepository repository;
    private final PaymentOrderOutboxPersistenceMapper mapper;

    public PaymentOrderOutboxRepositoryAdapter(PaymentOrderOutboxReactiveRepository repository, PaymentOrderOutboxPersistenceMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Mono<Void> append(PaymentOrderOutboxMessage message) {
        return repository.append(message.orderId(), message.topic(), message.eventType(), message.payload());
    }

    public Mono<List<OutboxMessage>> claimPendingBatch(int batchSize) {
        return repository.claimPendingBatch(batchSize)
                .<OutboxMessage>map(mapper::toDomain)
                .collectList();
    }

    public Mono<Void> markForRetry(String id, String error) {
        return repository.markForRetry(Long.valueOf(id), error);
    }

    public Mono<Void> markPublished(String id) {
        return repository.markPublished(Long.valueOf(id));
    }
}
