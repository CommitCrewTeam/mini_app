package com.miniecommerce.shipping.app.job;

import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingOutboxJpaEntity;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingOutboxJpaRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;

@Component
public class ShippingOutboxPublishingJob {

    private static final Logger log = LoggerFactory.getLogger(ShippingOutboxPublishingJob.class);
    private static final int BATCH_SIZE = 50;

    private final ShippingOutboxJpaRepository outboxRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;

    public ShippingOutboxPublishingJob(ShippingOutboxJpaRepository outboxRepository,
                                       KafkaTemplate<String, String> kafkaTemplate) {
        this.outboxRepository = outboxRepository;
        this.kafkaTemplate = kafkaTemplate;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-interval-ms:1000}")
    @Transactional
    public void publishPending() {
        List<ShippingOutboxJpaEntity> batch =
                outboxRepository.claimPendingBatch(OffsetDateTime.now(), BATCH_SIZE);
        for (ShippingOutboxJpaEntity msg : batch) {
            try {
                kafkaTemplate.send(msg.topic, msg.messageKey, msg.payload).get();
                msg.status = "PUBLISHED";
                msg.publishedAt = OffsetDateTime.now();
                msg.lastError = null;
                outboxRepository.save(msg);
            } catch (Exception e) {
                log.error("Failed to publish outbox id={}", msg.id, e);
                msg.attempts = msg.attempts + 1;
                msg.lastError = e.getMessage();
                msg.nextAttemptAt = OffsetDateTime.now().plusSeconds(Math.min(60L * msg.attempts, 300L));
                outboxRepository.save(msg);
            }
        }
    }
}
