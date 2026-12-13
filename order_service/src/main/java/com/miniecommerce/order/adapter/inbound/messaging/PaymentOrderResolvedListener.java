package com.miniecommerce.order.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.order.app.port.outbound.persistence.OrderInboxPort;
import com.miniecommerce.order.app.service.OrderPaymentTrackingService;
import com.miniecommerce.order.domain.event.PaymentOrderResolved;

import java.util.Set;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/**
 * Closes the place-order saga when payment_order_service publishes the final result.
 *
 * <p>The local status update commits first. The inventory commit/release call runs after that
 * transaction, so a failing HTTP call is retried without moving the order twice.
 */
@Component
public class PaymentOrderResolvedListener {
    private static final Set<String> TERMINAL_STATUSES =
            Set.of(PaymentOrderResolved.SUCCEEDED, PaymentOrderResolved.FAILED);

    private final ObjectMapper mapper;
    private final OrderInboxPort inbox;
    private final OrderPaymentTrackingService orders;
    private final TransactionalOperator transactions;

    public PaymentOrderResolvedListener(
            ObjectMapper mapper,
            OrderInboxPort inbox,
            OrderPaymentTrackingService orders,
            TransactionalOperator transactions) {
        this.mapper = mapper;
        this.inbox = inbox;
        this.orders = orders;
        this.transactions = transactions;
    }

    @KafkaListener(
            topics = "${app.kafka.topics.order-payment-result:payment_order.payment_result.reply.order}",
            groupId = "${spring.kafka.consumer.group-id}")
    @FlowStep(
            flow = "place_order",
            id = "payment_order.payment_result.reply.order",
            next = @FlowNext(step = "order.apply_payment_result", via = FlowTransport.LOCAL))
    public void handle(String payload) throws Exception {
        PaymentOrderResolved result = mapper.readValue(payload, PaymentOrderResolved.class);
        validate(result);

        inbox.insertIfAbsent("order.payment_result", result.orderId())
                .flatMap(
                        inserted ->
                                !inserted ? Mono.empty() : orders.applyPaymentResult(result))
                .as(transactions::transactional)
                // Remote stock settlement is idempotent; retry it on every redelivery.
                .then(orders.settleStockReservation(result.orderId(), result.paid()))
                .block();
    }

    private void validate(PaymentOrderResolved result) {
        if (result.orderId() == null
                || !TERMINAL_STATUSES.contains(result.paymentOrderSagaState())) {
            throw new IllegalArgumentException("Invalid PaymentOrderResolved event");
        }
    }
}
