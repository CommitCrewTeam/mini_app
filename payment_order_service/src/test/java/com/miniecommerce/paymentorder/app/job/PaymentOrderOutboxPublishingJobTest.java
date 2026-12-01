package com.miniecommerce.paymentorder.app.job;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderOutboxRepositoryPort;
import com.miniecommerce.paymentorder.domain.OutboxMessage;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class PaymentOrderOutboxPublishingJobTest {
  final PaymentOrderOutboxRepositoryPort outbox = mock(PaymentOrderOutboxRepositoryPort.class);
  final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
  final OutboxMessage message = new OutboxMessage("stable-id", "order-1", "PaymentOrder", "order-1",
      "StartPaymentCommand", "payment_worker.execute_order.command", "{}");
  PaymentOrderOutboxPublishingJob job;

  @BeforeEach void setup() {
    ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
    ReactiveTransaction tx = mock(ReactiveTransaction.class);
    when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
    when(manager.commit(tx)).thenReturn(Mono.empty());
    when(manager.rollback(tx)).thenReturn(Mono.empty());
    when(outbox.lockNextPending()).thenReturn(Mono.just(message), Mono.empty());
    job = new PaymentOrderOutboxPublishingJob(outbox, kafka, TransactionalOperator.create(manager));
  }

  @Test void waitsForBrokerAckAndPreservesMessageIdentity() {
    CompletableFuture<SendResult<String, String>> ack = new CompletableFuture<>();
    when(kafka.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
      ProducerRecord<String, String> record = invocation.getArgument(0);
      assertEquals("order-1", record.key());
      assertEquals("payment_worker.execute_order.command", record.topic());
      assertEquals("stable-id", new String(record.headers().lastHeader("message_id").value(), StandardCharsets.UTF_8));
      assertEquals("{}", record.value());
      verify(outbox, never()).markPublished(anyString());
      ack.complete(new SendResult<>(record, null));
      return ack;
    });
    when(outbox.markPublished(message.id())).thenReturn(Mono.empty());
    StepVerifier.create(job.publishUnsentPaymentMessages()).verifyComplete();
    verify(outbox).markPublished("stable-id");
    verify(outbox, never()).markForRetry(anyString(), anyString());
  }

  @Test void brokerFailureKeepsMessageForRetry() {
    when(kafka.send(any(ProducerRecord.class)))
        .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker unavailable")));
    when(outbox.markForRetry(eq("stable-id"), anyString())).thenReturn(Mono.empty());
    StepVerifier.create(job.publishUnsentPaymentMessages()).verifyComplete();
    verify(outbox).markForRetry(eq("stable-id"), contains("broker unavailable"));
    verify(outbox, never()).markPublished(anyString());
  }
}
