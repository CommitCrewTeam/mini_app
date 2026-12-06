package com.miniecommerce.inventory.adapter.inbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.inventory.domain.InventoryFlowPojo.ReserveStockCommand;
import com.miniecommerce.inventory.domain.event.StockReservedEvent;
import com.miniecommerce.inventory.app.port.outbound.messaging.PublishStockReservedEventPort;
import com.miniecommerce.inventory.app.service.ReserveStockService;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class ReserveStockCommandListener {
  private static final Logger log = LoggerFactory.getLogger(ReserveStockCommandListener.class);
  private final ObjectMapper mapper;
  private final ReserveStockService service;
  private final StringRedisTemplate redis;
  private final PublishStockReservedEventPort stockReservedEvents;

  public ReserveStockCommandListener(
      ObjectMapper mapper,
      ReserveStockService service,
      StringRedisTemplate redis,
      PublishStockReservedEventPort stockReservedEvents) {
    this.mapper = mapper;
    this.service = service;
    this.redis = redis;
    this.stockReservedEvents = stockReservedEvents;
  }

  @KafkaListener(
      topics = "${app.kafka.topics.reserve-stock-command:inventory.reserve_stock.command}",
      groupId = "${spring.kafka.consumer.group-id}")
  public void handleReserveStockCommand(String payload) throws JsonProcessingException {
    ReserveStockCommand command = mapper.readValue(payload, ReserveStockCommand.class);
    String fingerprint = ReserveStockService.fingerprint(command);
    String key =
        "inventory:reserve-stock:v1:"
            + Base64.getUrlEncoder()
                .withoutPadding()
                .encodeToString(command.orderId().getBytes(StandardCharsets.UTF_8));
    String cached = null;
    try {
      cached = redis.opsForValue().get(key);
    } catch (RuntimeException failure) {
      log.warn(
          "Redis unavailable; using durable reservation deduplication orderId={}",
          command.orderId());
    }
    if (cached != null) {
      if (!cached.equals(fingerprint))
        throw new IllegalArgumentException("Idempotency key payload conflict");
      return;
    }
    // Kafka thread waits for the reactive transaction to COMMIT before returning/committing offset.
    String status = service.reserve(command).block();
    if (!StockReservedEvent.RESERVED.equals(status) && !StockReservedEvent.REJECTED.equals(status)) {
      throw new IllegalStateException("Unexpected stock reservation status: " + status);
    }
    // Publish both outcomes before caching so a failed publish remains retryable.
    stockReservedEvents.publishStockReservationResult(command.orderId(), status);
    try {
      // Never cache PROCESSING: a crash before DB commit must remain retryable.
      redis.opsForValue().set(key, fingerprint, Duration.ofDays(7));
    } catch (RuntimeException failure) {
      log.warn("Redis cache write failed after reservation commit orderId={}", command.orderId());
    }
  }
}
