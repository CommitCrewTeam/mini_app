package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.order.app.port.outbound.persistence.OrderInboxPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class OrderInboxAdapter implements OrderInboxPort {
  private final OrderInboxReactiveRepository repository;

  public OrderInboxAdapter(OrderInboxReactiveRepository repository) {
    this.repository = repository;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Mono<Boolean> insertIfAbsent(String consumer, Long eventId) {
    if (consumer == null || consumer.isBlank() || consumer.length() > 100) {
      return Mono.error(
          new IllegalArgumentException("Inbox consumer must contain 1 to 100 characters"));
    }
    if (eventId == null) {
      return Mono.error(new IllegalArgumentException("Inbox eventId is required"));
    }
    return repository.insertIfAbsent(consumer, eventId);
  }
}
