package com.miniecommerce.order.app.port.outbound.persistence;

import reactor.core.publisher.Mono;

/** Idempotency gate for Kafka consumers: one business effect per event id. */
public interface OrderInboxPort {
  Mono<Boolean> insertIfAbsent(String consumer, Long eventId);
}
