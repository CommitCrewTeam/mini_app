package com.miniecommerce.common.messaging.outbox;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.miniecommerce.common.messaging.kafka.KafkaMessageMapperImpl;

import java.nio.charset.StandardCharsets;
import java.util.List;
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

class OutboxRelayTest {
    final OutboxRelayPort outbox = mock(OutboxRelayPort.class);
    final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    OutboxRelay relay;

    @BeforeEach
    void setup() {
        ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
        ReactiveTransaction tx = mock(ReactiveTransaction.class);
        when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
        when(manager.commit(tx)).thenReturn(Mono.empty());
        when(manager.rollback(tx)).thenReturn(Mono.empty());
        relay = new OutboxRelay(outbox, kafka, new KafkaMessageMapperImpl(), TransactionalOperator.create(manager));
    }

    record TestMessage(String id,
            String key,
            String eventType,
            String topic,
            String payload)
            implements OutboxMessage {
    }

    private OutboxMessage enqueue() {
        var message = new TestMessage("m1", "42", "CreatePaymentOrderCommand", "payment.commands", "{}");
        when(outbox.claimPendingBatch(anyInt())).thenReturn(Mono.just(List.of(message)));
        return message;
    }

    @Test
    void waitsForBrokerAckAndMarksPublished() {
        CompletableFuture<SendResult<String, String>> ack = new CompletableFuture<>();
        when(kafka.send(any(ProducerRecord.class))).thenAnswer(invocation -> {
            ProducerRecord<String, String> record = invocation.getArgument(0);
            assertEquals("payment.commands", record.topic());
            assertEquals("42", record.key());
            assertEquals("m1", new String(record.headers().lastHeader("message_id").value(), StandardCharsets.UTF_8));
            assertEquals("{}", record.value());
            verify(outbox, never()).markPublished(anyString());
            ack.complete(new SendResult<>(record, null));
            return ack;
        });
        when(outbox.markPublished("m1")).thenReturn(Mono.empty());

        enqueue();
        StepVerifier.create(relay.publishPending()).verifyComplete();

        verify(outbox).markPublished("m1");
        verify(outbox, never()).markForRetry(anyString(), anyString());
    }

    @Test
    void brokerFailureKeepsMessageForRetry() {
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker unavailable")));
        when(outbox.markForRetry(eq("m1"), anyString())).thenReturn(Mono.empty());

        enqueue();
        StepVerifier.create(relay.publishPending()).verifyComplete();

        verify(outbox).markForRetry(eq("m1"), contains("broker unavailable"));
        verify(outbox, never()).markPublished(anyString());
    }
}
