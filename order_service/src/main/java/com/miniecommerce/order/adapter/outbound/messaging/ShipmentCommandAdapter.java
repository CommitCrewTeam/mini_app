package com.miniecommerce.order.adapter.outbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.order.app.port.outbound.messaging.PublishShipmentCommandPort;
import com.miniecommerce.order.app.port.outbound.persistence.OrderOutboxRepositoryPort;
import com.miniecommerce.order.domain.OrderFlowKeys;
import com.miniecommerce.order.domain.OrderFlowPojo.ShipmentCommand;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class ShipmentCommandAdapter implements PublishShipmentCommandPort {
  private final OrderOutboxRepositoryPort outbox;
  private final ObjectMapper mapper;
  private final String topic;

  public ShipmentCommandAdapter(
      OrderOutboxRepositoryPort outbox,
      ObjectMapper mapper,
      @Value("${app.kafka.topics.create-shipment-command:order.create_shipment.command.shipping}")
          String topic) {
    this.outbox = outbox;
    this.mapper = mapper;
    this.topic = topic;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Mono<Void> publish(ShipmentCommand command) {
    return Mono.fromCallable(() -> mapper.writeValueAsString(command))
        .flatMap(
            payload ->
                outbox.append(
                    OrderFlowKeys.shipmentCommand(command.orderId()),
                    command.orderId().toString(),
                    topic,
                    "ShipmentCommand",
                    payload));
  }
}
