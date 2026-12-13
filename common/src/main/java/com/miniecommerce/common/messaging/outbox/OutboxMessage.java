package com.miniecommerce.common.messaging.outbox;

import com.miniecommerce.common.messaging.kafka.KafkaMessage;

/**
 * A KafkaMessage that lives in the outbox table; the relay polls and publishes it.
 * Outbox-specific fields (eventType, paymentWorkerSagaVersion...) stay on each service's own record.
 */
public interface OutboxMessage extends KafkaMessage {
}
