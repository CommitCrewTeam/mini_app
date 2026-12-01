package com.miniecommerce.ledger.adapter.outbound.messaging;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Component
public class LedgerOutboxPublisher {
    private final DatabaseClient db;
    private final KafkaTemplate<String, String> kafka;
    private final TransactionalOperator tx;

    public LedgerOutboxPublisher(DatabaseClient db, KafkaTemplate<String, String> kafka, TransactionalOperator tx) {
        this.db = db;
        this.kafka = kafka;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-delay-ms:1000}")
    public Mono<Void> publishPending() {
        return Mono.defer(() -> Flux.range(0, 50).concatMap(index -> publishOne()).then());
    }

    private Mono<Void> publishOne() {
        return db.sql("""
                SELECT id, aggregate_id, topic, payload FROM ledger_outbox
                WHERE published_at IS NULL AND next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
                """)
            .map((r, m) -> new Message(r.get("id", String.class), r.get("aggregate_id", String.class),
                r.get("topic", String.class), r.get("payload", String.class))).one()
            .flatMap(message -> Mono.fromCallable(() -> kafka.send(message.topic(), message.aggregate(), message.payload()))
                .subscribeOn(Schedulers.boundedElastic()).flatMap(Mono::fromFuture).map(sent -> true)
                .onErrorResume(error -> db.sql("""
                        UPDATE ledger_outbox SET attempts = attempts + 1,
                        next_attempt_at = CURRENT_TIMESTAMP + make_interval(secs => LEAST(300, power(2, LEAST(attempts, 8)))::int),
                        last_error = :error WHERE id = :id
                        """).bind("id", message.id()).bind("error", error.getClass().getSimpleName())
                    .fetch().rowsUpdated().thenReturn(false))
                .flatMap(sent -> !sent ? Mono.empty() : db.sql("""
                        UPDATE ledger_outbox SET published_at = CURRENT_TIMESTAMP, last_error = NULL WHERE id = :id
                        """).bind("id", message.id()).fetch().rowsUpdated().then()))
            .as(tx::transactional);
    }

    private record Message(String id, String aggregate, String topic, String payload) {}
}
