package com.miniecommerce.paymentworker.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentworker.app.port.inbound.PaymentWorkerUseCase;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerInboxPort;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentCommand;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/**
 * Consumes the worker command topic with three concurrent consumers, one per partition. The inbox
 * makes redelivery and rebalances idempotent.
 */
@Component
public class ExecutePaymentCommandListener {
    private final ObjectMapper mapper;
    private final Validator validator;
    private final PaymentWorkerUseCase payments;
    private final PaymentWorkerInboxPort inbox;
    private final TransactionalOperator tx;

    public ExecutePaymentCommandListener(
            ObjectMapper mapper,
            Validator validator,
            PaymentWorkerUseCase payments,
            PaymentWorkerInboxPort inbox,
            TransactionalOperator tx) {
        this.mapper = mapper;
        this.validator = validator;
        this.payments = payments;
        this.inbox = inbox;
        this.tx = tx;
    }

    @KafkaListener(
            topics = "${app.kafka.topics.worker-command:payment_order.execute_order.command.payment_worker}",
            groupId = "${spring.kafka.consumer.group-id}",
            containerFactory = "paymentWorkerConcurrentKafkaListenerContainerFactory",
            concurrency = "3")
    public void handle(String payload, @Header("message_id") byte[] messageId) throws Exception {
        PaymentCommand command = mapper.readValue(payload, PaymentCommand.class);
        var violations = validator.validate(command);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        UUID eventId = toEventId(new String(messageId, StandardCharsets.UTF_8));
        inbox
                .insertIfAbsent("payment-worker.start", eventId)
                .flatMap(inserted -> inserted ? payments.createPaymentAttempt(command).then() : Mono.empty())
                .as(tx::transactional)
                .block();
    }

    /**
     * Normalizes the Kafka message_id header to a UUID for inbox dedupe.
     *
     * <p>Some producers send a UUID, others send a numeric outbox id (e.g. "16"). The inbox stores
     * event_id as UUID, so non-UUID ids are converted deterministically to keep dedupe stable.
     */
    static UUID toEventId(String rawMessageId) {
        String value = rawMessageId == null ? "" : rawMessageId.trim();
        if (value.isEmpty()) {
            throw new IllegalArgumentException("message_id header is required");
        }
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException notUuid) {
            return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
        }
    }
}
