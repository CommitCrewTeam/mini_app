package com.miniecommerce.debcred.adapter.outbound.persistence.jdbc;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.kafka.KafkaMessage;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateOutboxPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.event.BalanceUpdateCommand;
import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class BalanceUpdateOutboxJdbcRepository implements BalanceUpdateOutboxPort {
    public record Message(long entryId, String topic, String payload, int attempts) {}
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final String topic;

    public BalanceUpdateOutboxJdbcRepository(JdbcTemplate jdbc, ObjectMapper mapper,
            @Value("${app.kafka.topics.execute-command}") String topic) {
        this.jdbc = jdbc;
        this.mapper = mapper;
        this.topic = topic;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueue(List<BalanceUpdateEntry> entries) {
        var messages = entries.stream().map(entry -> new Message(entry.getId(), topic,
                KafkaMessage.serialize(mapper, "BalanceUpdateCommand", BalanceUpdateCommand.of(
                        entry.getImportId(), entry.getId(), entry.getAccountId(),
                        entry.getDirection().name(), entry.getAmount(), entry.getCurrency())), 0)).toList();
        jdbc.batchUpdate("INSERT INTO balance_update_outbox (entry_id, topic, payload) VALUES (?, ?, ?)",
                messages, 100, (ps, message) -> {
                    ps.setLong(1, message.entryId());
                    ps.setString(2, message.topic());
                    ps.setString(3, message.payload());
                });
    }

    // Caller holds the transaction until ACKs are recorded; other relays skip locked rows.
    public List<Message> claimPendingBatch(int size) {
        return jdbc.query("""
                SELECT entry_id, topic, payload, attempts FROM balance_update_outbox
                WHERE status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY next_attempt_at, entry_id LIMIT ? FOR UPDATE SKIP LOCKED
                """, (rs, row) -> new Message(rs.getLong("entry_id"), rs.getString("topic"),
                rs.getString("payload"), rs.getInt("attempts")), size);
    }

    public void markPublished(long entryId) {
        jdbc.update("""
                UPDATE balance_update_outbox SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP,
                    last_error = NULL WHERE entry_id = ?
                """, entryId);
    }

    public void markForRetry(Message message, Throwable error) {
        jdbc.update("""
                UPDATE balance_update_outbox SET attempts = attempts + 1, last_error = ?,
                    next_attempt_at = ? WHERE entry_id = ?
                """, error.toString(), OffsetDateTime.now().plusSeconds(
                Math.min(5L * (message.attempts() + 1L), 300L)), message.entryId());
    }
}
