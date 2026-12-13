package com.miniecommerce.common.messaging.outbox;

import java.util.List;

/**
 * Relay-side outbox operations for blocking (JPA) services.
 */
public interface BlockingOutboxPort {

    List<OutboxMessage> claimPendingBatch(int batchSize);

    void markForRetry(String id, String error);

    void markPublished(String id);
}
