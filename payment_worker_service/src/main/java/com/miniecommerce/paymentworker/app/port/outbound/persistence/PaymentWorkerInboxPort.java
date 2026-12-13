package com.miniecommerce.paymentworker.app.port.outbound.persistence;

import com.miniecommerce.common.messaging.inbox.InboxPort;

import java.util.UUID;

/**
 * Idempotency gate for Kafka consumers: one business effect per event id.
 */
public interface PaymentWorkerInboxPort extends InboxPort<UUID> {
}
