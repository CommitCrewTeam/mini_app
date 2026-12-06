package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc;
import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.mapper.PaymentWorkerOutboxPersistenceMapper;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import com.miniecommerce.paymentworker.domain.OutboxMessage;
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
  public Mono<Void> append(String id, String orderId, String topic, String eventType, String payload, long sagaVersion) {
    return repository.append(id, orderId, topic, eventType, payload, sagaVersion);
  }
  public Mono<OutboxMessage> lockNextPending() {
    return repository.lockNextPending().map(mapper::toDomain);
  }
  public Mono<Void> markForRetry(String id, String error) {
    return repository.markForRetry(id, error);
  }
  public Mono<Void> markPublished(String id) {
    return repository.markPublished(id);
  }
}
