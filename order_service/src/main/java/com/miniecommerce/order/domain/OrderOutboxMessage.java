package com.miniecommerce.order.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.kafka.KafkaMessage;
import com.miniecommerce.common.messaging.outbox.OutboxMessage;

/**
 * Order outbox row; key is the order id used as the Kafka key.
 */
public record OrderOutboxMessage(
        String id,
        String orderId,
        String eventType,
        String topic,
        String payload)
        implements OutboxMessage {

    @Override
    public String key() {
        return orderId;
    }

    public static OrderOutboxMessage of(
            ObjectMapper mapper, String id, String orderId, String topic, String eventType, Object payload) {
        return new OrderOutboxMessage(id, orderId, eventType, topic,
                KafkaMessage.serialize(mapper, eventType, payload));
    }
}
