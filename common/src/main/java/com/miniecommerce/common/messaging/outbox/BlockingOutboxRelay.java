package com.miniecommerce.common.messaging.outbox;

import com.miniecommerce.common.messaging.kafka.KafkaMessageMapper;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;

/**
 * Publishes pending outbox rows for blocking (JPA) services; mirrors OutboxRelay.
 */
public class BlockingOutboxRelay {
    private static final int MAX_BATCH = 50;

    private final BlockingOutboxPort outbox;
    private final KafkaTemplate<String, String> kafka;
    private final KafkaMessageMapper mapper;

    public BlockingOutboxRelay(BlockingOutboxPort outbox, KafkaTemplate<String, String> kafka,
                               KafkaMessageMapper mapper) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.mapper = mapper;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-delay-ms:1000}")
    @Transactional
    public void publishPending() {
        for (OutboxMessage message : outbox.claimPendingBatch(MAX_BATCH)) {
            try {
                kafka.send(mapper.toKafkaRecord(message)).get();
                outbox.markPublished(message.id());
            } catch (Exception e) {
                outbox.markForRetry(message.id(), e.getClass().getSimpleName() + ": " + e.getMessage());
            }
        }
    }
}
