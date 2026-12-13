package com.miniecommerce.paymentworker.domain;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.kafka.KafkaMessage;
import com.miniecommerce.common.messaging.outbox.OutboxMessage;

/**
 * Worker outbox row; paymentWorkerSagaVersion pins the row to the accepted transition.
 */
public record PaymentWorkerOutboxMessage(
        String id,
        String orderId,
        String eventType,
        String topic,
        String payload,
        long paymentWorkerSagaVersion)
        implements OutboxMessage {

    @Override
    public String key() {
        return orderId;
    }

    public static PaymentWorkerOutboxMessage of(
            ObjectMapper mapper, String id, String orderId, String topic, String eventType,
            Object payload, long paymentWorkerSagaVersion) {
        return new PaymentWorkerOutboxMessage(id, orderId, eventType, topic,
                KafkaMessage.serialize(mapper, eventType, payload), paymentWorkerSagaVersion);
    }
}
