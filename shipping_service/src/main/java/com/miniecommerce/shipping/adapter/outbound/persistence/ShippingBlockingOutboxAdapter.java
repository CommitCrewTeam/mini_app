package com.miniecommerce.shipping.adapter.outbound.persistence;

import com.miniecommerce.common.messaging.outbox.BlockingOutboxPort;
import com.miniecommerce.common.messaging.outbox.OutboxMessage;
import com.miniecommerce.shipping.adapter.outbound.persistence.mapper.ShippingOutboxPersistenceMapper;

import java.time.OffsetDateTime;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Blocking outbox port for the shared relay; owns shipping's retry policy.
 */
@Component
public class ShippingBlockingOutboxAdapter implements BlockingOutboxPort {
    private static final Logger log = LoggerFactory.getLogger(ShippingBlockingOutboxAdapter.class);

    private final ShippingOutboxJpaRepository repository;
    private final ShippingOutboxPersistenceMapper messageMapper;

    public ShippingBlockingOutboxAdapter(ShippingOutboxJpaRepository repository,
                                         ShippingOutboxPersistenceMapper messageMapper) {
        this.repository = repository;
        this.messageMapper = messageMapper;
    }

    @Override
    public List<OutboxMessage> claimPendingBatch(int batchSize) {
        return repository.claimPendingBatch(OffsetDateTime.now(), batchSize).stream()
                .map(entity -> (OutboxMessage) messageMapper.toMessage(entity))
                .toList();
    }

    @Override
    public void markForRetry(String id, String error) {
        repository.findById(id).ifPresent(message -> {
            message.attempts = message.attempts + 1;
            message.lastError = error;
            message.nextAttemptAt = OffsetDateTime.now().plusSeconds(Math.min(60L * message.attempts, 300L));
            repository.save(message);
            log.error("Failed to publish outbox id={} attempts={}: {}", id, message.attempts, error);
        });
    }

    @Override
    public void markPublished(String id) {
        repository.findById(id).ifPresent(message -> {
            message.status = "PUBLISHED";
            message.publishedAt = OffsetDateTime.now();
            message.lastError = null;
            repository.save(message);
        });
    }
}
