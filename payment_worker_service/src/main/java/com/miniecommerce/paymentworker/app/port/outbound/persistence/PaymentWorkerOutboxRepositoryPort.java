package com.miniecommerce.paymentworker.app.port.outbound.persistence;
import com.miniecommerce.paymentworker.domain.OutboxMessage;
import reactor.core.publisher.Mono;
public interface PaymentWorkerOutboxRepositoryPort {
  Mono<Void> append(String id, String orderId, String topic, String eventType, String payload, long sagaVersion);
  Mono<OutboxMessage> lockNextPending();
  Mono<Void> markForRetry(String id, String error);
  Mono<Void> markPublished(String id);
}
