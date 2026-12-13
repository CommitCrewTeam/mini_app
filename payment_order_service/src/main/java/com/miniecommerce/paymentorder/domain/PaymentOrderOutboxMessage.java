package com.miniecommerce.paymentorder.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.kafka.KafkaMessage;
import com.miniecommerce.common.messaging.outbox.OutboxMessage;

/**
 * Payment-order outbox row; key is the order id used as the Kafka key.
 */
public record PaymentOrderOutboxMessage(
        String id,
        Long orderId,
        String eventType,
        String topic,
        String payload)
        implements OutboxMessage {

    @Override
    public String key() {
        return String.valueOf(orderId);
    }

    public static PaymentOrderOutboxMessage of(
            ObjectMapper mapper, Long orderId, String topic, String eventType, Object payload) {
        return new PaymentOrderOutboxMessage(null, orderId, eventType, topic,
                KafkaMessage.serialize(mapper, eventType, payload));
    }
}
