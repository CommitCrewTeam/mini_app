package com.miniecommerce.paymentorder.app.port.outbound.persistence;
import com.miniecommerce.paymentorder.domain.OutboxMessage;
import reactor.core.publisher.Mono;
public interface PaymentOrderOutboxRepositoryPort {
  Mono<Void> append(Long orderId, String topic, String eventType, String payload);
  Mono<OutboxMessage> lockNextPending();
  Mono<Void> markForRetry(Long id, String error);
  Mono<Void> markPublished(Long id);
}
