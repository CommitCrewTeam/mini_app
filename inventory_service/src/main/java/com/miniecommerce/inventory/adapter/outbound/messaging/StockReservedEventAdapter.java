package com.miniecommerce.inventory.adapter.outbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.inventory.domain.event.StockReservedEvent;
import com.miniecommerce.inventory.app.port.outbound.messaging.PublishStockReservedEventPort;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class StockReservedEventAdapter implements PublishStockReservedEventPort {

  private final KafkaTemplate<String, String> kafka;
  private final ObjectMapper mapper;
  private final String stockReservedEventTopic;

  public StockReservedEventAdapter(
      KafkaTemplate<String, String> kafka,
      ObjectMapper mapper,
      @Value("${app.kafka.topics.stock-reserved-event:inventory.reserve_stock.reply}")
          String stockReservedEventTopic) {
    this.kafka = kafka;
    this.mapper = mapper;
    this.stockReservedEventTopic = stockReservedEventTopic;
  }

  @Override
  public void publishStockReservationResult(String orderId, String status) {
    if (!StockReservedEvent.RESERVED.equals(status) && !StockReservedEvent.REJECTED.equals(status)) {
      throw new IllegalArgumentException("Unsupported stock reservation status: " + status);
    }
    // One immutable reservation outcome per order; retries must keep the same event ID.
    String eventId = UUID.nameUUIDFromBytes(
        ("inventory.reserve_stock.reply:v1:" + orderId + ":" + status)
            .getBytes(StandardCharsets.UTF_8)).toString();
    StockReservedEvent reply =
        new StockReservedEvent(eventId, orderId, status, 1);
    try {
      kafka
          .send(stockReservedEventTopic, orderId, mapper.writeValueAsString(reply))
          .get(15, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while publishing stock reserved reply", e);
    } catch (Exception e) {
      throw new IllegalStateException(
          "Cannot publish stock reserved reply for orderId=" + orderId, e);
    }
  }
}
