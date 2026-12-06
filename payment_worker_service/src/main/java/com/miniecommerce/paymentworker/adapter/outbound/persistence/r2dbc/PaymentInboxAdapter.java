package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.paymentworker.app.port.outbound.persistence.InboxPort;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class PaymentInboxAdapter implements InboxPort {
  private final InboxReactiveRepository repository;
  public PaymentInboxAdapter(InboxReactiveRepository repository) {
    this.repository = repository;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public Mono<Boolean> insertIfAbsent(String consumer, UUID eventId) {
    if (consumer == null || consumer.isBlank() || consumer.length() > 100) {
      return Mono.error(new IllegalArgumentException("Inbox consumer must contain 1 to 100 characters"));
    }
    if (eventId == null) {
      return Mono.error(new IllegalArgumentException("Inbox eventId is required"));
    }
    return repository.insertIfAbsent(consumer, eventId);
  }
}
