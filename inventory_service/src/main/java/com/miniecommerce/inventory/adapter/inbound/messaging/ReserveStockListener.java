package com.miniecommerce.inventory.adapter.inbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.ReserveStock;
import com.miniecommerce.common.messaging.StockReserved;
import com.miniecommerce.inventory.adapter.outbound.messaging.SagaReplyPublisher;
import com.miniecommerce.inventory.app.service.ReserveStockService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

@Component
public class ReserveStockListener {
    private static final Logger log = LoggerFactory.getLogger(ReserveStockListener.class);
    private final ObjectMapper mapper;
    private final ReserveStockService service;
    private final StringRedisTemplate redis;
    private final SagaReplyPublisher sagaReplyPublisher;

    public ReserveStockListener(ObjectMapper mapper, ReserveStockService service, StringRedisTemplate redis,
                                SagaReplyPublisher sagaReplyPublisher) {
        this.mapper = mapper;
        this.service = service;
        this.redis = redis;
        this.sagaReplyPublisher = sagaReplyPublisher;
    }

    @KafkaListener(topics = "${app.kafka.topics.inventory-commands:inventory.commands}",
            groupId = "${spring.kafka.consumer.group-id}")
    public void receive(String payload) throws JsonProcessingException {
        ReserveStock command = mapper.readValue(payload, ReserveStock.class);
        String fingerprint = ReserveStockService.fingerprint(command);
        String key = "inventory:reserve-stock:v1:" + Base64.getUrlEncoder().withoutPadding()
                .encodeToString(command.orderId().getBytes(StandardCharsets.UTF_8));
        String cached = null;
        try {
            cached = redis.opsForValue().get(key);
        } catch (RuntimeException failure) {
            log.warn("Redis unavailable; using durable reservation deduplication orderId={}", command.orderId());
        }
        if (cached != null) {
            if (!cached.equals(fingerprint)) throw new IllegalArgumentException("Idempotency key payload conflict");
            return;
        }
        // Kafka thread waits for the reactive transaction to COMMIT before returning/committing offset.
        String status = service.reserve(command).block();
        if (StockReserved.RESERVED.equals(status)) {
            // Publish before caching success so a failed publish is retried by Kafka.
            sagaReplyPublisher.stockReserved(command.orderId());
        }
        try {
            // Never cache PROCESSING: a crash before DB commit must remain retryable.
            redis.opsForValue().set(key, fingerprint, Duration.ofDays(7));
        } catch (RuntimeException failure) {
            log.warn("Redis cache write failed after reservation commit orderId={}", command.orderId());
        }
    }
}
