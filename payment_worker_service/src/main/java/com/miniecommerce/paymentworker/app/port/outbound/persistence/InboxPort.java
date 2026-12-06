package com.miniecommerce.paymentworker.app.port.outbound.persistence;

import java.util.UUID;
import reactor.core.publisher.Mono;

public interface InboxPort {
  Mono<Boolean> insertIfAbsent(String handler, UUID messageId);
}
