package com.miniecommerce.shipping.domain;

import com.miniecommerce.common.messaging.outbox.OutboxMessage;

/**
 * Shipping outbox row; key is the order id used as the Kafka key.
 */
public record ShippingOutboxMessage(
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
}
