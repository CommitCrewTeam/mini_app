package com.miniecommerce.paymentorder.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.paymentorder.domain.PaymentOrderOutboxMessage;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.PaymentCommand;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderInboxPort;
import com.miniecommerce.paymentorder.app.port.inbound.PaymentOrderUseCase;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderOutboxRepositoryPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Component
public class CreatePaymentCommandListener {
    private final ObjectMapper mapper;
    private final Validator validator;
    private final PaymentOrderUseCase payments;
    private final PaymentOrderInboxPort inbox;
    private final TransactionalOperator transactions;
    private final PaymentOrderOutboxRepositoryPort outbox;
    private final String workerCommandTopic;

    public CreatePaymentCommandListener(
            ObjectMapper mapper, Validator validator, PaymentOrderUseCase payments,
            PaymentOrderInboxPort inbox, TransactionalOperator transactions,
            PaymentOrderOutboxRepositoryPort outbox,
            @Value("${app.kafka.topics.worker-command:payment_order.execute_order.command.payment_worker}")
            String workerCommandTopic) {
        this.mapper = mapper;
        this.validator = validator;
        this.payments = payments;
        this.inbox = inbox;
        this.transactions = transactions;
        this.outbox = outbox;
        this.workerCommandTopic = workerCommandTopic;
    }

    @KafkaListener(
            topics = "${app.kafka.topics.create-payment-command:order.create_payment.command.payment_order}",
            groupId = "${spring.kafka.consumer.group-id}")
    @FlowStep(
            flow = "place_order",
            id = "order.create_payment.command.payment_order",
            next = @FlowNext(step = "payment_order.create", via = FlowTransport.LOCAL))
    public void handle(String payload) throws Exception {
        PaymentCommand command = mapper.readValue(payload, PaymentCommand.class);
        var violations = validator.validate(command);
        if (!violations.isEmpty()) {
            throw new ConstraintViolationException(violations);
        }
        // Dedupe by business key (orderId). Message envelope id is for tracing only.
        inbox.insertIfAbsent("payment-order.create-payment", command.orderId())
                .flatMap(inserted -> inserted
                        ? payments.createPaymentOrder(command)
                        .then(outbox.append(PaymentOrderOutboxMessage.of(mapper, command.orderId(),
                                workerCommandTopic, "ExecutePaymentCommand", command)))
                        : Mono.<Void>empty())
                .as(transactions::transactional)
                .block();
    }
}
