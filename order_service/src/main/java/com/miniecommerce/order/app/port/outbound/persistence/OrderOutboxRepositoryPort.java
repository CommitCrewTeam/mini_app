package com.miniecommerce.order.app.port.outbound.persistence;
import com.miniecommerce.order.domain.OutboxMessage;
import reactor.core.publisher.Mono;
public interface OrderOutboxRepositoryPort {
  Mono<Void> append(String id, String orderId, String topic, String eventType, String payload);
  Mono<OutboxMessage> lockNextPending();
  Mono<Void> markForRetry(String id, String error);
  Mono<Void> markPublished(String id);
}
