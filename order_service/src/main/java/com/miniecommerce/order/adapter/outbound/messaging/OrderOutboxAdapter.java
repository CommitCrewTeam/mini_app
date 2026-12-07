package com.miniecommerce.order.adapter.outbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.order.app.port.outbound.messaging.PublishOrderEventPort;
import com.miniecommerce.order.app.port.outbound.persistence.OrderOutboxRepositoryPort;
import com.miniecommerce.order.domain.event.OrderPlacedEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class OrderOutboxAdapter implements PublishOrderEventPort {
  private final OrderOutboxRepositoryPort outbox;
  private final ObjectMapper mapper;
  private final String orderTopic;

  public OrderOutboxAdapter(
      OrderOutboxRepositoryPort outbox,
      ObjectMapper mapper,
      @Value("${app.kafka.topics.order-placed}") String orderTopic) {
    this.outbox = outbox;
    this.mapper = mapper;
    this.orderTopic = orderTopic;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Mono<Void> publishOrderCreated(OrderPlacedEvent event) {
    try {
      String payload = mapper.writeValueAsString(event);
      return outbox.append(
          event.eventId(), event.orderId().toString(), orderTopic, "OrderPlacedEvent", payload);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Cannot serialize outbox message", e);
    }
  }
}
