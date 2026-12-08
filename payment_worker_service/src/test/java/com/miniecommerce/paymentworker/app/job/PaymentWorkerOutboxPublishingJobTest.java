package com.miniecommerce.paymentworker.app.job;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.common.saga.SagaFailMode;
import com.miniecommerce.common.saga.SagaFailInjection;
import com.miniecommerce.common.saga.SagaFaultAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.kafka.support.SendResult;
import org.junit.jupiter.api.AfterEach;
import java.util.Map;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import com.miniecommerce.paymentworker.domain.OutboxMessage;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class PaymentWorkerOutboxPublishingJobTest {
  final PaymentWorkerOutboxRepositoryPort outbox = mock(PaymentWorkerOutboxRepositoryPort.class);
  final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
  PaymentWorkerOutboxPublishingJob job;
  AnnotationConfigApplicationContext context;
  TransactionalOperator operator;

  @AfterEach void closeContext() {
    context.close();
  }

  @BeforeEach void setup() {
    ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
    ReactiveTransaction tx = mock(ReactiveTransaction.class);
    when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
    when(manager.commit(tx)).thenReturn(Mono.empty());
    when(manager.rollback(tx)).thenReturn(Mono.empty());
    when(outbox.markPublished(anyString())).thenReturn(Mono.empty());
    when(outbox.markForRetry(anyString(), anyString())).thenReturn(Mono.empty());
    when(kafka.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
    operator = TransactionalOperator.create(manager);
    context = new AnnotationConfigApplicationContext();
    context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",
        Map.of("app.kafka.topics.worker-reply", "worker.reply")));
    context.register(SagaFaultAutoConfiguration.class);
    context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
    context.registerBean("kafkaTemplate", KafkaTemplate.class, () -> kafka);
    context.registerBean(PaymentWorkerOutboxPublishingJob.class,
        () -> new PaymentWorkerOutboxPublishingJob(outbox, context.getBean(KafkaTemplate.class), operator));
    context.refresh();
    job = context.getBean(PaymentWorkerOutboxPublishingJob.class);
  }

  private OutboxMessage enqueue(String steps) {
    String payload = "{\"paymentOrderId\":\"p1\",\"sagaVersion\":3,"
        + "\"sagaState\":\"AUTHORIZED\",\"status\":\"PROCESSING\","
        + "\"ledgerHoldId\":\"h1\",\"saga_step_fail\":" + steps + "}";
    OutboxMessage message = new OutboxMessage("m1", "p1", "Payment", "p1",
        "PaymentStatusChanged", "worker.reply", payload);
    when(outbox.lockNextPending()).thenReturn(Mono.just(message), Mono.empty());
    return message;
  }

  private ProducerRecord<String, String> sentRecord() {
    ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
    verify(kafka).send(captor.capture());
    return captor.getValue();
  }

  @Test void injectedFailurePublishesFailedReplyAndMarksPublished() throws Exception {
    enqueue("[\"PAYMENT\"]");
    StepVerifier.create(job.publishUnsentPaymentMessages()).verifyComplete();
    var record = sentRecord();
    var envelope = new ObjectMapper().readTree(record.value());
    assertEquals("SAGA_ERROR", envelope.get("type").asText());
    assertEquals("INTERNAL_ERROR", envelope.get("code").asText());
    var payload = envelope.get("data");
    assertEquals("FAILED", payload.get("status").asText());
    assertEquals("FAILED", payload.get("sagaState").asText());
    assertEquals("p1", payload.get("paymentOrderId").asText());
    assertEquals(3, payload.get("sagaVersion").asLong());
    assertEquals("h1", payload.get("ledgerHoldId").asText());
    assertEquals("worker.reply", record.topic());
    assertEquals("p1", record.key());
    assertEquals("m1", new String(record.headers().lastHeader("message_id").value(),
        java.nio.charset.StandardCharsets.UTF_8));
    verify(outbox).markPublished("m1");
    verify(outbox, never()).markForRetry(anyString(), anyString());
  }

  @Test void unmatchedMessagePublishesOriginalPayload() {
    var message = enqueue("[]");
    StepVerifier.create(job.publishUnsentPaymentMessages()).verifyComplete();
    assertEquals(message.payload(), sentRecord().value());
    verify(outbox).markPublished("m1");
  }

  @Test void publishExceptionRetriesWithoutMarkingPublished() {
    enqueue("[\"PAYMENT\"]");
    when(kafka.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("Kafka unavailable")));
    StepVerifier.create(job.publishUnsentPaymentMessages()).verifyComplete();
    verify(outbox).markForRetry(eq("m1"), contains("Kafka unavailable"));
    verify(outbox, never()).markPublished(anyString());
  }

  @SagaFailInjection(step = SagaStepFail.PAYMENT, mode = SagaFailMode.TIMEOUT,
      topic = "worker.reply", eventType = "PaymentStatusChanged")
  static class TimeoutRule {}

  @Test void timeoutRetriesWithoutSendingOrMarkingPublished() {
    context.close();
    context = new AnnotationConfigApplicationContext();
    context.register(SagaFaultAutoConfiguration.class, TimeoutRule.class);
    context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
    context.registerBean("kafkaTemplate", KafkaTemplate.class, () -> kafka);
    context.refresh();
    job = new PaymentWorkerOutboxPublishingJob(outbox, context.getBean(KafkaTemplate.class), operator);
    enqueue("[\"PAYMENT\"]");
    StepVerifier.create(job.publishUnsentPaymentMessages()).verifyComplete();
    verify(kafka, never()).send(any(ProducerRecord.class));
    verify(outbox).markForRetry(eq("m1"), contains("SagaFaultInjectedException"));
    verify(outbox, never()).markPublished(anyString());
  }

  @Test void otherTopicIsNotModified() {
    var message = enqueue("[\"PAYMENT\"]");
    var record = new ProducerRecord<String, String>("other.reply", "p1", message.payload());
    record.headers().add("event_type", "PaymentStatusChanged".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    context.getBean(KafkaTemplate.class).send(record).join();
    assertSame(record, sentRecord());
  }

  @Test void otherEventTypeIsNotModified() {
    var message = enqueue("[\"PAYMENT\"]");
    var record = new ProducerRecord<String, String>("worker.reply", "p1", message.payload());
    record.headers().add("event_type", "OtherEvent".getBytes(java.nio.charset.StandardCharsets.UTF_8));
    context.getBean(KafkaTemplate.class).send(record).join();
    assertSame(record, sentRecord());
  }
}

