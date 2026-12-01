package com.miniecommerce.paymentorder.app.port.outbound.persistence;
import com.miniecommerce.paymentorder.domain.OutboxMessage;
import reactor.core.publisher.Mono;
public interface PaymentOrderOutboxRepositoryPort {
  Mono<Void> append(String id, String orderId, String topic, String eventType, String payload);
  Mono<OutboxMessage> lockNextPending();
  Mono<Void> markForRetry(String id, String error);
  Mono<Void> markPublished(String id);
}
