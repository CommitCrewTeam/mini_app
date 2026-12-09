package com.miniecommerce.paymentworker.app.job;

import java.nio.charset.StandardCharsets;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.common.saga.SagaFailInjection;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.springframework.kafka.core.KafkaTemplate;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import com.miniecommerce.paymentworker.domain.OutboxMessage;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Component
@SagaFailInjection(step = SagaStepFail.PAYMENT,
    topic = "${app.kafka.topics.worker-reply:payment_worker.execute_order.reply.payment_order}",
    eventType = "PaymentStatusChanged")
public class PaymentWorkerOutboxPublishingJob {
  private final PaymentWorkerOutboxRepositoryPort outbox;
  private final KafkaTemplate<String, String> kafka;
  private final TransactionalOperator tx;

  public PaymentWorkerOutboxPublishingJob(
      PaymentWorkerOutboxRepositoryPort outbox, KafkaTemplate<String, String> kafka, TransactionalOperator tx) {
    this.outbox = outbox;
    this.kafka = kafka;
    this.tx = tx;
  }

  @Scheduled(fixedDelayString = "${app.outbox.poll-delay-ms:1000}")
  public Mono<Void> publishUnsentPaymentMessages() {
    return Mono.defer(
        () -> Flux.range(0, 50).concatMap(index -> publishNextOutboxMessage()).then());
  }

  private Mono<Void> publishNextOutboxMessage() {
    return outbox.lockNextPending()
        .flatMap(
            message ->
                Mono.fromCallable(
                        () -> kafka.send(toKafkaRecord(message)))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap(Mono::fromFuture)
                    .map(sent -> true)
                    .onErrorResume(
                        error ->
                            outbox.markForRetry(message.id(),
                                error.getClass().getSimpleName() + ": " + error.getMessage())
                                .thenReturn(false))
                    .flatMap(
                        sent ->
                            !sent
                                ? Mono.empty()
                                : outbox.markPublished(message.id())))
        .as(tx::transactional);
  }

  private ProducerRecord<String, String> toKafkaRecord(OutboxMessage message) {
    var record = new ProducerRecord<String, String>(message.topic(), message.messageKey(), message.payload());
    record.headers().add("message_id", message.id().getBytes(StandardCharsets.UTF_8));
    record.headers().add("event_type", message.eventType().getBytes(StandardCharsets.UTF_8));
    record.headers().add("aggregate_type", message.aggregateType().getBytes(StandardCharsets.UTF_8));
    record.headers().add("aggregate_id", message.aggregateId().getBytes(StandardCharsets.UTF_8));
    return record;
  }
}
