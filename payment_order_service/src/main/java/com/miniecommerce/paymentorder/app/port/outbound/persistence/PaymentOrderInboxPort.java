package com.miniecommerce.paymentorder.app.port.outbound.persistence;

import com.miniecommerce.common.messaging.inbox.InboxPort;

/**
 * Idempotency gate for Kafka consumers: one business effect per event id.
 */
public interface PaymentOrderInboxPort extends InboxPort<Long> {
}
