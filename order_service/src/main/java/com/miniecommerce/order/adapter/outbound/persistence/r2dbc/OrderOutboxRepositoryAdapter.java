package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper.OrderOutboxPersistenceMapper;
import com.miniecommerce.order.app.port.outbound.persistence.OrderOutboxRepositoryPort;
import com.miniecommerce.order.domain.OutboxMessage;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;
@Repository
public class OrderOutboxRepositoryAdapter implements OrderOutboxRepositoryPort {
  private final OrderOutboxReactiveRepository repository;
  private final OrderOutboxPersistenceMapper mapper;
  public OrderOutboxRepositoryAdapter(OrderOutboxReactiveRepository repository, OrderOutboxPersistenceMapper mapper) {
    this.repository = repository;
    this.mapper = mapper;
  }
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
