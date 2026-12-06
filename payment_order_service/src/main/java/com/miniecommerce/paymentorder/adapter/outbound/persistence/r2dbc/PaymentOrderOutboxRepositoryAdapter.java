package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper.PaymentOrderOutboxPersistenceMapper;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderOutboxRepositoryPort;
import com.miniecommerce.paymentorder.domain.OutboxMessage;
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
  public Mono<Void> append(String id, String orderId, String topic, String eventType, String payload) {
    return repository.append(id, orderId, topic, eventType, payload);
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
