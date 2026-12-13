package com.miniecommerce.common.messaging.inbox;

import reactor.core.publisher.Mono;

/**
 * Consumer idempotency gate shared by Kafka listeners: insertIfAbsent returns true only for the
 * first delivery of (consumer, eventId). Each service extends it with its own eventId type.
 */
public interface InboxPort<E> {
    Mono<Boolean> insertIfAbsent(String consumer, E eventId);

    static <E> Mono<E> validate(String consumer, E eventId) {
        if (consumer == null || consumer.isBlank() || consumer.length() > 100) {
            return Mono.error(
                    new IllegalArgumentException("Inbox consumer must contain 1 to 100 characters"));
        }
        if (eventId == null) {
            return Mono.error(new IllegalArgumentException("Inbox eventId is required"));
        }
        return Mono.just(eventId);
    }
}
