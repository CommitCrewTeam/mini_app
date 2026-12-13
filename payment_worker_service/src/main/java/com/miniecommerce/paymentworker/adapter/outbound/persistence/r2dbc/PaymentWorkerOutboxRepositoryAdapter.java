package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.messaging.outbox.OutboxMessage;
import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.mapper.PaymentWorkerOutboxPersistenceMapper;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import com.miniecommerce.paymentworker.domain.PaymentWorkerOutboxMessage;

import java.util.List;

import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

@Repository
public class PaymentWorkerOutboxRepositoryAdapter implements PaymentWorkerOutboxRepositoryPort {
    private final PaymentWorkerOutboxReactiveRepository repository;
    private final PaymentWorkerOutboxPersistenceMapper mapper;

    public PaymentWorkerOutboxRepositoryAdapter(PaymentWorkerOutboxReactiveRepository repository, PaymentWorkerOutboxPersistenceMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public Mono<Void> append(PaymentWorkerOutboxMessage message) {
        return repository.append(message.id(), message.orderId(), message.topic(), message.eventType(), message.payload(), message.paymentWorkerSagaVersion());
    }

    public Mono<List<OutboxMessage>> claimPendingBatch(int batchSize) {
        return repository.claimPendingBatch(batchSize)
                .<OutboxMessage>map(mapper::toDomain)
                .collectList();
    }

    public Mono<Void> markForRetry(String id, String error) {
        return repository.markForRetry(id, error);
    }

    public Mono<Void> markPublished(String id) {
        return repository.markPublished(id);
    }
}
