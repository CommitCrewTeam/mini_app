package com.miniecommerce.order.adapter.outbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.order.domain.OrderFlowPojo.PaymentCommand;
import com.miniecommerce.order.app.port.outbound.messaging.PublishPaymentCommandPort;
import com.miniecommerce.order.domain.OrderFlowKeys;
import com.miniecommerce.order.domain.OrderOutboxMessage;
import org.springframework.beans.factory.annotation.Value;
import com.miniecommerce.order.app.port.outbound.persistence.OrderOutboxRepositoryPort;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class PaymentCommandAdapter implements PublishPaymentCommandPort {
    private final OrderOutboxRepositoryPort outbox;
    private final ObjectMapper mapper;
    private final String topic;

    public PaymentCommandAdapter(
            OrderOutboxRepositoryPort outbox,
            ObjectMapper mapper,
            @Value("${app.kafka.topics.create-payment-command:order.create_payment.command.payment_order}") String topic) {
        this.outbox = outbox;
        this.mapper = mapper;
        this.topic = topic;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Mono<Void> publish(PaymentCommand command) {
        return outbox.append(OrderOutboxMessage.of(mapper, OrderFlowKeys.paymentCommand(command.orderId()),
                command.orderId().toString(), topic, "CreatePaymentOrderCommand", command));
    }
}
