package com.miniecommerce.order.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.order.app.port.outbound.persistence.OrderInboxPort;
import com.miniecommerce.order.app.service.OrderShipmentTrackingService;
import com.miniecommerce.order.domain.event.ShipmentResult;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/**
 * Consumes the shipping_service reply of the create-shipment command and moves the order to
 * SHIPPING. Deduplication uses the order id, so a redelivered reply moves the order once.
 */
@Component
public class ShipmentResultListener {

  private final ObjectMapper mapper;
  private final OrderInboxPort inbox;
  private final OrderShipmentTrackingService shipments;
  private final TransactionalOperator transactions;

  public ShipmentResultListener(
      ObjectMapper mapper,
      OrderInboxPort inbox,
      OrderShipmentTrackingService shipments,
      TransactionalOperator transactions) {
    this.mapper = mapper;
    this.inbox = inbox;
    this.shipments = shipments;
    this.transactions = transactions;
  }

  @KafkaListener(
      topics = "${app.kafka.topics.shipment-result:shipping.shipment_result.reply.order}",
      groupId = "${spring.kafka.consumer.group-id}")
  @FlowStep(
      flow = "place_order",
      id = "shipping.shipment_result.reply.order",
      next = @FlowNext(step = "order.apply_shipment_result", via = FlowTransport.LOCAL))
  public void handle(String payload) throws Exception {
    ShipmentResult result = mapper.readValue(payload, ShipmentResult.class);
    validate(result);

    inbox.insertIfAbsent("order.shipment_result", result.orderId())
        .flatMap(inserted -> !inserted ? Mono.empty() : shipments.applyShipmentResult(result))
        .as(transactions::transactional)
        .block();
  }

  private void validate(ShipmentResult result) {
    if (result.orderId() == null
        || result.status() == null
        || result.status().isBlank()
        || (!ShipmentResult.CREATED.equals(result.status())
            && !ShipmentResult.FAILED.equals(result.status()))) {
      throw new IllegalArgumentException("Invalid ShipmentResult event");
    }
  }
}
