package com.miniecommerce.common.messaging.outbox;

import com.miniecommerce.common.messaging.kafka.KafkaMessageMapper;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/**
 * Publishes pending outbox rows; one instance per service with an outbox port.
 */
public class OutboxRelay {
    private static final int MAX_BATCH = 50;

    private final OutboxRelayPort outbox;
    private final KafkaTemplate<String, String> kafka;
    private final KafkaMessageMapper mapper;
    private final TransactionalOperator tx;

    public OutboxRelay(OutboxRelayPort outbox, KafkaTemplate<String, String> kafka,
                       KafkaMessageMapper mapper, TransactionalOperator tx) {
        this.outbox = outbox;
        this.kafka = kafka;
        this.mapper = mapper;
        this.tx = tx;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-delay-ms:1000}")
    public Mono<Void> publishPending() {
        return Mono.defer(() -> outbox.claimPendingBatch(MAX_BATCH)
                        .flatMapMany(Flux::fromIterable)
                        .concatMap(this::publishOne)
                        .then())
                .as(tx::transactional);
    }

    private Mono<Void> publishOne(OutboxMessage message) {
        return Mono.fromCallable(() -> kafka.send(mapper.toKafkaRecord(message)))
                .subscribeOn(Schedulers.boundedElastic())
                .flatMap(Mono::fromFuture)
                .map(sent -> true)
                .onErrorResume(error -> outbox.markForRetry(message.id(),
                                error.getClass().getSimpleName() + ": " + error.getMessage())
                        .thenReturn(false))
                .flatMap(sent -> !sent ? Mono.empty() : outbox.markPublished(message.id()));
    }
}
