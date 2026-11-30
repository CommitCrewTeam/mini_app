package com.miniecommerce.order.adapter.outbound.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.concurrent.TimeUnit;

@Component
public class OrderOutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OrderOutboxPublisher.class);
    private final JdbcTemplate jdbc;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate transactions;

    public OrderOutboxPublisher(JdbcTemplate jdbc, KafkaTemplate<String, String> kafka,
                                PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.kafka = kafka;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    // One row/transaction: concurrent instances skip locked rows. Crash releases the lock.
    // This is a separate relay transaction, never the order creation transaction.
    @Scheduled(fixedDelayString = "${app.outbox.poll-delay-ms:1000}")
    public void publishPending() {
        for (int i = 0; i < 50; i++) {
            Boolean found = transactions.execute(status -> publishOne());
            if (!Boolean.TRUE.equals(found)) break;
        }
    }

    private boolean publishOne() {
        List<Message> messages = jdbc.query("""
                SELECT id, aggregate_id, topic, payload FROM order_outbox
                WHERE published_at IS NULL AND next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (rs, row) -> new Message(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4)));
        if (messages.isEmpty()) return false;
        Message message = messages.getFirst();
        try {
            kafka.send(message.topic(), message.aggregateId(), message.payload()).get(15, TimeUnit.SECONDS);
        } catch (Exception failure) {
            if (failure instanceof InterruptedException) Thread.currentThread().interrupt();
            jdbc.update("""
                    UPDATE order_outbox SET attempts = attempts + 1,
                    next_attempt_at = CURRENT_TIMESTAMP + make_interval(secs => LEAST(300, power(2, LEAST(attempts, 8)))::int),
                    last_error = ? WHERE id = ?
                    """, failure.getClass().getSimpleName(), message.id());
            log.warn("Outbox delivery failed messageId={}; will retry", message.id(), failure);
            return true;
        }
        // A failure here must roll back. Retrying the same ID after an ambiguous ACK is safe.
        jdbc.update("UPDATE order_outbox SET published_at = CURRENT_TIMESTAMP, last_error = NULL WHERE id = ?", message.id());
        return true;
    }

    private record Message(String id, String aggregateId, String topic, String payload) {}
}
