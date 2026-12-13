package com.miniecommerce.common.messaging.outbox;

import java.util.List;

import reactor.core.publisher.Mono;

/**
 * Relay-side outbox operations; each publishing service adds its own append method.
 */
public interface OutboxRelayPort {

    Mono<List<OutboxMessage>> claimPendingBatch(int batchSize);

    Mono<Void> markForRetry(String id, String error);

    Mono<Void> markPublished(String id);
}
