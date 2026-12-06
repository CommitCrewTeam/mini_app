package com.miniecommerce.order.adapter.outbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.order.domain.OrderFlowPojo.ReserveStockCommand;
import com.miniecommerce.order.app.port.outbound.messaging.PublishOrderEventPort;
import com.miniecommerce.order.domain.event.OrderPlacedEvent;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import com.miniecommerce.order.app.port.outbound.persistence.OrderOutboxRepositoryPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class OrderOutboxAdapter implements PublishOrderEventPort {
  private final OrderOutboxRepositoryPort outbox;
  private final ObjectMapper mapper;
  private final String orderTopic;
  private final String inventoryTopic;

  public OrderOutboxAdapter(
      OrderOutboxRepositoryPort outbox,
      ObjectMapper mapper,
      @Value("${app.kafka.topics.order-placed}") String orderTopic,
      @Value("${app.kafka.topics.reserve-stock-command:inventory.reserve_stock.command}")
          String inventoryTopic) {
    this.outbox = outbox;
    this.mapper = mapper;
    this.orderTopic = orderTopic;
    this.inventoryTopic = inventoryTopic;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Mono<Void> publishOrderCreated(OrderPlacedEvent event) {
    if (event.items().isEmpty())
      throw new AppException(ErrorCode.BAD_REQUEST, "Order must contain items");
    var items =
        event.items().stream()
            .map(
                item -> {
                  long id;
                  try {
                    id = Long.parseLong(item.productId());
                  } catch (NumberFormatException e) {
                    throw new AppException(
                        ErrorCode.BAD_REQUEST, "productId must be a numeric inventory phone ID");
                  }
                  if (id <= 0 || item.quantity() <= 0)
                    throw new AppException(ErrorCode.BAD_REQUEST, "Invalid stock item");
                  return new ReserveStockCommand.Item(id, item.quantity());
                })
            .toList();
    String messageId = UUID.randomUUID().toString();
    return append(event.eventId(), event.orderId(), orderTopic, event)
        .then(
            append(
                messageId,
                event.orderId(),
                inventoryTopic,
                new ReserveStockCommand(messageId, event.orderId(), 1, items)));
  }

  private Mono<Void> append(String id, String orderId, String topic, Object event) {
    try {
      return outbox.append(id, orderId, topic,
          event instanceof ReserveStockCommand ? "ReserveStockCommand" : "OrderPlacedEvent",
          mapper.writeValueAsString(event));
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Cannot serialize outbox message", e);
    }
  }
}
