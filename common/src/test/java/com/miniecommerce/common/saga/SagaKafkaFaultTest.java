package com.miniecommerce.common.saga;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.domain.SagaStepFail;

import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.FilteredClassLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

@SuppressWarnings({"unchecked", "rawtypes"})
class SagaKafkaFaultTest {
    final ObjectMapper mapper = new ObjectMapper();
    final KafkaTemplate<String, String> transport = mock(KafkaTemplate.class);
    final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(SagaFaultAutoConfiguration.class))
            .withBean(ObjectMapper.class, () -> mapper)
            .withBean("kafkaTemplate", KafkaTemplate.class, () -> transport)
            .withPropertyValues("test.reply=payment.reply");

    @SagaFailInjection(step = SagaStepFail.PAYMENT, topic = "${test.reply}", eventType = "PaymentWorkerExecuted")
    static class PaymentPublisher {
    }

    @SagaFailInjection(step = SagaStepFail.PAYMENT, topic = "payment.reply",
            eventType = "PaymentWorkerExecuted", mode = SagaFailMode.TIMEOUT)
    static class TimeoutPublisher {
    }

    static class MultipleReplies {
        @SagaFailInjection(step = SagaStepFail.PAYMENT, topic = "payment.reply", eventType = "PaymentWorkerExecuted")
        @SagaFailInjection(step = SagaStepFail.SHIPPING, topic = "shipping.reply", eventType = "ShippingReply",
                failureFields = "state", failureStatus = "REJECTED")
        public void publish() {
        }
    }

    public record PaymentReply(long paymentOrderId,
            long paymentWorkerSagaVersion,
            String paymentWorkerSagaState) {
    }

    ProducerRecord<String, String> record(String topic, String event, String steps) {
        var record = new ProducerRecord<String, String>(topic, 2, 1234L, "42",
                "{\"paymentOrderId\":42,\"paymentWorkerSagaVersion\":3,\"paymentWorkerSagaState\":\"SUCCEEDED\","
                        + "\"saga_step_fail\":" + steps + "}");
        record.headers().add("event_type", event.getBytes(StandardCharsets.UTF_8));
        record.headers().add("message_id", "m1".getBytes(StandardCharsets.UTF_8));
        return record;
    }

    KafkaTemplate<String, String> template(org.springframework.context.ApplicationContext context) {
        when(transport.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        return context.getBean(KafkaTemplate.class);
    }

    ProducerRecord<String, String> sent() {
        ArgumentCaptor<ProducerRecord<String, String>> captor = ArgumentCaptor.forClass(ProducerRecord.class);
        verify(transport).send(captor.capture());
        return captor.getValue();
    }

    @Test
    void annotationAlonePublishesSharedEnvelopeAndPreservesMetadata() {
        runner.withBean(PaymentPublisher.class).run(context -> {
            assertNull(context.getStartupFailure());
            var original = record("payment.reply", "PaymentWorkerExecuted", "[\"PAYMENT\"]");
            template(context).send(original).join();
            var sent = sent();
            KafkaErrorMessage error = mapper.readValue(sent.value(), KafkaErrorMessage.class);
            assertEquals(KafkaErrorMessage.TYPE, error.type());
            assertEquals(1, error.version());
            assertEquals("INTERNAL_ERROR", error.code());
            assertEquals(SagaStepFail.PAYMENT, error.step());
            assertEquals("FAILED", error.data().get("paymentWorkerSagaState").asText());
            assertEquals(42, error.data().get("paymentOrderId").asLong());
            assertEquals(3, error.data().get("paymentWorkerSagaVersion").asLong());
            assertEquals(original.topic(), sent.topic());
            assertEquals(original.partition(), sent.partition());
            assertEquals(original.timestamp(), sent.timestamp());
            assertEquals(original.key(), sent.key());
            assertArrayEquals(original.headers().toArray(), sent.headers().toArray());
            assertEquals("SUCCEEDED", mapper.readTree(original.value()).get("paymentWorkerSagaState").asText());
        });
    }

    @Test
    void timeoutDoesNotPublish() {
        runner.withBean(TimeoutPublisher.class).run(context -> {
            var kafka = template(context);
            CompletionException error = assertThrows(CompletionException.class,
                    () -> kafka.send(record("payment.reply", "PaymentWorkerExecuted", "[\"PAYMENT\"]")).join());
            assertInstanceOf(RuntimeException.class, error.getCause());
            assertEquals("SagaFaultInjectedException", error.getCause().getClass().getSimpleName());
            verify(transport, never()).send(any(ProducerRecord.class));
        });
    }

    @Test
    void noAnnotationLeavesMessageUntouched() {
        runner.run(context -> {
            var original = record("payment.reply", "PaymentWorkerExecuted", "[\"PAYMENT\"]");
            template(context).send(original).join();
            assertSame(original, sent());
        });
    }

    @Test
    void unrelatedTopicEventOrStepPassesThrough() {
        runner.withBean(PaymentPublisher.class).run(context -> {
            var kafka = template(context);
            for (var original : java.util.List.of(
                    record("other.reply", "PaymentWorkerExecuted", "[\"PAYMENT\"]"),
                    record("payment.reply", "Command", "[\"PAYMENT\"]"),
                    record("payment.reply", "PaymentWorkerExecuted", "[\"SHIPPING\"]"))) {
                clearInvocations(transport);
                kafka.send(original).join();
                assertSame(original, sent());
            }
        });
    }

    @Test
    void repeatableMethodAnnotationSupportsOtherReplySchemas() {
        runner.withBean(MultipleReplies.class).run(context -> {
            var original = new ProducerRecord<String, String>("shipping.reply", "42",
                    "{\"orderId\":42,\"state\":\"SHIPPED\",\"sagaStepFail\":[\"SHIPPING\"]}");
            original.headers().add("event_type", "ShippingReply".getBytes(StandardCharsets.UTF_8));
            template(context).send(original).join();
            var error = mapper.readValue(sent().value(), KafkaErrorMessage.class);
            assertEquals(SagaStepFail.SHIPPING, error.step());
            assertEquals("REJECTED", error.data().get("state").asText());
            assertFalse(error.data().has("status"));
        });
    }

    @Test
    void transportFailureIsNotConvertedToAnErrorReply() {
        runner.withBean(PaymentPublisher.class).run(context -> {
            var kafka = template(context);
            var failure = new IllegalStateException("broker unavailable");
            when(transport.send(any(ProducerRecord.class))).thenReturn(CompletableFuture.failedFuture(failure));
            var original = record("payment.reply", "PaymentWorkerExecuted", "[]");
            var error = assertThrows(CompletionException.class, () -> kafka.send(original).join());
            assertSame(failure, error.getCause());
            assertSame(original, sent());
        });
    }

    @Test
    void commonReaderAcceptsNormalAndErrorRepliesWithStrictMapper() throws Exception {
        var data = mapper.readTree("{\"paymentOrderId\":42,\"paymentWorkerSagaVersion\":3,"
                + "\"paymentWorkerSagaState\":\"FAILED\"}");
        var envelope = KafkaErrorMessage.of(com.miniecommerce.common.exception.ErrorCode.CONFLICT,
                "Payment declined", SagaStepFail.PAYMENT, data);
        var expected = new PaymentReply(42, 3, "FAILED");
        assertEquals(expected, KafkaReplyMessages.readValue(mapper, data.toString(), PaymentReply.class));
        assertEquals(expected, KafkaReplyMessages.readValue(mapper,
                mapper.writeValueAsString(envelope), PaymentReply.class));
        var invalid = mapper.valueToTree(envelope);
        ((com.fasterxml.jackson.databind.node.ObjectNode) invalid).put("version", 99);
        assertThrows(IllegalArgumentException.class,
                () -> KafkaReplyMessages.readValue(mapper, invalid.toString(), PaymentReply.class));
    }

    @Test
    void conflictingRulesFailStartup() {
        runner.withBean(PaymentPublisher.class).withBean(TimeoutPublisher.class).run(context ->
                assertNotNull(context.getStartupFailure()));
    }

    @Test
    void commonCanLoadWithoutKafka() {
        new ApplicationContextRunner().withConfiguration(AutoConfigurations.of(SagaFaultAutoConfiguration.class))
                .withClassLoader(new FilteredClassLoader("org.springframework.kafka", "org.apache.kafka"))
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    assertFalse(context.containsBean("sagaKafkaFaultAspect"));
                });
    }
}
