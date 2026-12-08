package com.miniecommerce.paymentorder.app.port.outbound.persistence;

import reactor.core.publisher.Mono;

public interface InboxPort {
  Mono<Boolean> insertIfAbsent(String handler, Long eventId);
}
