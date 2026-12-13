package com.miniecommerce.paymentorder.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.saga.KafkaReplyMessages;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderRepositoryPort;
import com.miniecommerce.paymentorder.domain.event.PaymentWorkerExecuted;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;

@Component
public class PaymentWorkerReplyListener {
    private final ObjectMapper mapper;
    private final PaymentOrderRepositoryPort payments;
    private final TransactionalOperator tx;

    public PaymentWorkerReplyListener(ObjectMapper mapper,
                                      PaymentOrderRepositoryPort payments, TransactionalOperator tx) {
        this.mapper = mapper;
        this.payments = payments;
        this.tx = tx;
    }

    @KafkaListener(topics = "${app.kafka.topics.worker-reply:payment_worker.execute_order.reply.payment_order}",
            groupId = "${spring.kafka.consumer.group-id}")
    public void handle(String payload) throws Exception {
        PaymentWorkerExecuted reply = KafkaReplyMessages.readValue(mapper, payload, PaymentWorkerExecuted.class);
        if (reply.paymentOrderId() == null || reply.paymentWorkerSagaVersion() < 1
                || reply.paymentWorkerSagaState() == null || reply.paymentWorkerSagaState().isBlank()) {
            throw new IllegalArgumentException("Invalid PaymentWorkerExecuted event");
        }
        // Idempotency is enforced atomically in applyWorkerStatus (payment_worker_saga_version guard).
        payments.findByOrderId(reply.paymentOrderId())
                .switchIfEmpty(reactor.core.publisher.Mono.error(new IllegalStateException("Reply has no payment order: " + reply.paymentOrderId())))
                .flatMap(order -> payments.applyWorkerStatus(reply))
                .as(tx::transactional).block();
    }
}
