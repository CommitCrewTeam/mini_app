package com.miniecommerce.auth.adapter.outbound.messaging;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.concurrent.TimeUnit;

@Component
public class AccountOutboxPublisher {
    private final JdbcTemplate db;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionTemplate tx;
    public AccountOutboxPublisher(JdbcTemplate db, KafkaTemplate<String, String> kafka, PlatformTransactionManager manager) {
        this.db = db; this.kafka = kafka; this.tx = new TransactionTemplate(manager);
    }
    @Scheduled(fixedDelayString = "${app.outbox.poll-delay-ms:1000}")
    public void publish() {
        for (int i = 0; i < 50; i++) {
            if (!Boolean.TRUE.equals(tx.execute(status -> publishOne()))) break;
        }
    }
    private boolean publishOne() {
        var rows = db.query("""
                SELECT id,aggregate_id,topic,payload FROM account_outbox
                WHERE published_at IS NULL AND next_attempt_at<=CURRENT_TIMESTAMP
                ORDER BY created_at,id LIMIT 1 FOR UPDATE SKIP LOCKED
                """, (r, n) -> new Message(r.getString(1), r.getString(2), r.getString(3), r.getString(4)));
        if (rows.isEmpty()) return false;
        Message message = rows.getFirst();
        try {
            kafka.send(message.topic(), message.aggregate(), message.payload()).get(15, TimeUnit.SECONDS);
        } catch (Exception error) {
            if (error instanceof InterruptedException) Thread.currentThread().interrupt();
            db.update("""
                    UPDATE account_outbox SET attempts=attempts+1,last_error=?,
                    next_attempt_at=CURRENT_TIMESTAMP + make_interval(secs => LEAST(300,power(2,LEAST(attempts,8)))::int)
                    WHERE id=?
                    """, error.getClass().getSimpleName(), message.id());
            return true;
        }
        // DB failure after Kafka ACK rolls back; replay retains the same message ID.
        db.update("UPDATE account_outbox SET published_at=CURRENT_TIMESTAMP,last_error=NULL WHERE id=?", message.id());
        return true;
    }
    private record Message(String id, String aggregate, String topic, String payload) {}
}
