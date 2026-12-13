package com.miniecommerce.paymentworker.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.common.messaging.kafka.KafkaMessageMapperImpl;
import com.miniecommerce.common.messaging.outbox.OutboxMessage;
import com.miniecommerce.common.messaging.outbox.OutboxRelay;
import com.miniecommerce.common.saga.SagaFailInjection;
import com.miniecommerce.common.saga.SagaFailMode;
import com.miniecommerce.common.saga.SagaFaultAutoConfiguration;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import com.miniecommerce.paymentworker.domain.PaymentWorkerOutboxMessage;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class OutboxRelayFaultInjectionTest {
    final PaymentWorkerOutboxRepositoryPort outbox = mock(PaymentWorkerOutboxRepositoryPort.class);
    final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    AnnotationConfigApplicationContext context;

    @AfterEach
    void closeContext() {
        if (context != null) {
            context.close();
        }
    }

    private OutboxRelay relay() {
        ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
        ReactiveTransaction tx = mock(ReactiveTransaction.class);
        when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
        when(manager.commit(tx)).thenReturn(Mono.empty());
        when(manager.rollback(tx)).thenReturn(Mono.empty());
        return new OutboxRelay(outbox, context.getBean(KafkaTemplate.class),
                new KafkaMessageMapperImpl(), TransactionalOperator.create(manager));
    }

    private OutboxMessage enqueue(String steps) {
        String payload = "{\"paymentOrderId\":\"p1\",\"paymentWorkerSagaVersion\":3,"
                + "\"paymentWorkerSagaState\":\"AUTHORIZING\","
                + "\"ledgerHoldId\":\"h1\",\"saga_step_fail\":" + steps + "}";
        OutboxMessage message = new PaymentWorkerOutboxMessage("m1", "p1", "PaymentWorkerExecuted", "worker.reply", payload, 0L);
        when(outbox.claimPendingBatch(anyInt())).thenReturn(Mono.just(List.of(message)));
        return message;
    }

    private ProducerRecord<String, String> sentRecord() {
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(kafka).send(captor.capture());
        return captor.getValue();
    }

    @SagaFailInjection(step = SagaStepFail.PAYMENT,
            topic = "worker.reply", eventType = "PaymentWorkerExecuted")
    static class MessageErrorRule {
    }

    @SagaFailInjection(step = SagaStepFail.PAYMENT, mode = SagaFailMode.TIMEOUT,
            topic = "worker.reply", eventType = "PaymentWorkerExecuted")
    static class TimeoutRule {
    }

    @Test
    void injectedFailurePublishesFailedReplyAndMarksPublished() throws Exception {
        context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("test", Map.of("app.kafka.topics.worker-reply", "worker.reply")));
        context.register(SagaFaultAutoConfiguration.class, MessageErrorRule.class);
        context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
        context.registerBean("kafkaTemplate", KafkaTemplate.class, () -> kafka);
        context.refresh();
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        when(outbox.markPublished(anyString())).thenReturn(Mono.empty());

        enqueue("[\"PAYMENT\"]");
        StepVerifier.create(relay().publishPending()).verifyComplete();

        var record = sentRecord();
        var envelope = new ObjectMapper().readTree(record.value());
        assertEquals("SAGA_ERROR", envelope.get("type").asText());
        assertEquals("INTERNAL_ERROR", envelope.get("code").asText());
        var data = envelope.get("data");
        assertEquals("FAILED", data.get("paymentWorkerSagaState").asText());
        assertEquals("p1", data.get("paymentOrderId").asText());
        assertEquals(3, data.get("paymentWorkerSagaVersion").asLong());
        assertEquals("h1", data.get("ledgerHoldId").asText());
        assertEquals("worker.reply", record.topic());
        assertEquals("p1", record.key());
        assertEquals("m1", new String(record.headers().lastHeader("message_id").value(), StandardCharsets.UTF_8));
        verify(outbox).markPublished("m1");
        verify(outbox, never()).markForRetry(anyString(), anyString());
    }

    @Test
    void timeoutWithholdsReplyAndMarksForRetry() {
        context = new AnnotationConfigApplicationContext();
        context.register(SagaFaultAutoConfiguration.class, TimeoutRule.class);
        context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
        context.registerBean("kafkaTemplate", KafkaTemplate.class, () -> kafka);
        context.refresh();
        when(outbox.markForRetry(anyString(), anyString())).thenReturn(Mono.empty());

        enqueue("[\"PAYMENT\"]");
        StepVerifier.create(relay().publishPending()).verifyComplete();

        verify(kafka, never()).send(any(ProducerRecord.class));
        verify(outbox).markForRetry(eq("m1"), contains("SagaFaultInjectedException"));
        verify(outbox, never()).markPublished(anyString());
    }

    @Test
    void unmatchedMessagePublishesOriginalPayload() {
        context = new AnnotationConfigApplicationContext();
        context.register(SagaFaultAutoConfiguration.class, MessageErrorRule.class);
        context.registerBean(ObjectMapper.class, () -> new ObjectMapper());
        context.registerBean("kafkaTemplate", KafkaTemplate.class, () -> kafka);
        context.refresh();
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        when(outbox.markPublished(anyString())).thenReturn(Mono.empty());

        var message = enqueue("[]");
        StepVerifier.create(relay().publishPending()).verifyComplete();
        assertEquals(message.payload(), sentRecord().value());
        verify(outbox).markPublished("m1");
    }
}
