package com.miniecommerce.common.messaging.kafka;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Contract every message published to Kafka must satisfy, via the outbox or directly.
 */
public interface KafkaMessage {
    String id();

    String key();

    String topic();

    String payload();

    static String serialize(ObjectMapper mapper, String eventType, Object payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize kafka message " + eventType, e);
        }
    }
}
