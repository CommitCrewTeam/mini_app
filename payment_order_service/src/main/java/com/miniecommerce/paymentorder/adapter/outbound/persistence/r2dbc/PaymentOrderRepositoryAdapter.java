package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.domain.SagaStepFail;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentorder.domain.PaymentOrderOutboxMessage;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper.PaymentOrderPersistenceMapper;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderOutboxRepositoryPort;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderRepositoryPort;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import com.miniecommerce.paymentorder.domain.event.PaymentOrderResolved;
import com.miniecommerce.paymentorder.domain.event.PaymentWorkerExecuted;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.*;

@Repository
public class PaymentOrderRepositoryAdapter implements PaymentOrderRepositoryPort {

    private final PaymentOrderReactiveRepository repository;
    private final PaymentOrderOutboxRepositoryPort outbox;
    private final PaymentOrderPersistenceMapper mapper;
    private final ObjectMapper objectMapper;
    private final String orderPaymentResultTopic;

    public PaymentOrderRepositoryAdapter(
            PaymentOrderReactiveRepository repository,
            PaymentOrderOutboxRepositoryPort outbox,
            PaymentOrderPersistenceMapper mapper,
            ObjectMapper objectMapper,
            @Value("${app.kafka.topics.order-payment-result:payment_order.payment_result.reply.order}")
            String orderPaymentResultTopic) {
        this.repository = repository;
        this.outbox = outbox;
        this.mapper = mapper;
        this.objectMapper = objectMapper;
        this.orderPaymentResultTopic = orderPaymentResultTopic;
    }

    @Override
    public Mono<Void> applyWorkerStatus(PaymentWorkerExecuted event) {
        // payment_order's own state, derived from the worker's reply; the wire carries no bare
        // status, so payment_order never copies another service's vocabulary into its status column.
        PaymentStatus ownStatus = event.paymentOrderStatus();
        return repository
                .applyWorkerStatus(
                        event.paymentOrderId(),
                        event.paymentWorkerSagaVersion(),
                        event.paymentWorkerSagaState(),
                        ownStatus.name(),
                        event.ledgerHoldId(),
                        event.ledgerTxnId())
                .flatMap(
                        updated -> {
                            if (updated == 0 || !ownStatus.terminal()) {
                                return Mono.empty();
                            }
                            return appendPaymentOrderResolved(event, ownStatus);
                        });
    }

    /**
     * Publishes the final result in the same transaction that updates payment_order. A stale reply
     * updates zero rows above, so it never creates a wrong result event.
     */
    private Mono<Void> appendPaymentOrderResolved(PaymentWorkerExecuted event, PaymentStatus ownStatus) {
        return outbox.append(PaymentOrderOutboxMessage.of(objectMapper, event.paymentOrderId(),
                orderPaymentResultTopic, "PaymentOrderResolved",
                new PaymentOrderResolved(
                        event.paymentOrderId(),
                        ownStatus,
                        event.ledgerHoldId(),
                        event.ledgerTxnId(), event.sagaStepFail())));
    }

    @Override
    public Mono<PaymentOrderRecord> createIfAbsent(PaymentCommand c, PaymentStatus initial) {
        return repository.createIfAbsent(c.orderId(), c.sourceAccountId(), c.amount(), c.currency(), initial.name(), SagaStepFail.toNames(c.sagaStepFail()))
                .then(findByOrderId(c.orderId()))
                .flatMap(row -> row.command().equals(c) ? Mono.just(row)
                        : Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency payload conflict")));
    }

    @Override
    public Mono<PaymentOrderRecord> findByOrderId(Long id) {
        return repository.findById(id).map(mapper::toDomain);
    }


}
