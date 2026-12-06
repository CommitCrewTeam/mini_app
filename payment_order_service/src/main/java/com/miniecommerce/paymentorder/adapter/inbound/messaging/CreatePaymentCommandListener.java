package com.miniecommerce.paymentorder.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.PaymentCommand;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.InboxPort;
import com.miniecommerce.paymentorder.app.port.inbound.PaymentOrderUseCase;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderOutboxRepositoryPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Component
public class CreatePaymentCommandListener {
  private final ObjectMapper mapper;
  private final Validator validator;
  private final PaymentOrderUseCase payments;
  private final InboxPort inbox;
  private final TransactionalOperator transactions;
  private final PaymentOrderOutboxRepositoryPort outbox;
  private final String workerCommandTopic;

  public CreatePaymentCommandListener(
      ObjectMapper mapper, Validator validator, PaymentOrderUseCase payments,
      InboxPort inbox, TransactionalOperator transactions,
      PaymentOrderOutboxRepositoryPort outbox,
      @Value("${app.kafka.topics.worker-command:payment_worker.execute_order.command}") String workerCommandTopic) {
    this.mapper = mapper;
    this.validator = validator;
    this.payments = payments;
    this.inbox = inbox;
    this.transactions = transactions;
    this.outbox = outbox;
    this.workerCommandTopic = workerCommandTopic;
  }

  @KafkaListener(
      topics = "${app.kafka.topics.create-payment-command:payment_order.create_payment.command}",
      groupId = "${spring.kafka.consumer.group-id}")
  @FlowStep(
      flow = "place-order",
      id = "payment_order.create_payment.command",
      next = @FlowNext(step = "payment-order.create", via = FlowTransport.LOCAL))
  public void handle(String payload, @Header("message_id") byte[] messageId) throws Exception {
    UUID eventId = UUID.fromString(new String(messageId, StandardCharsets.UTF_8));
    PaymentCommand command = mapper.readValue(payload, PaymentCommand.class);
    var violations = validator.validate(command);
    if (!violations.isEmpty()) {
      throw new ConstraintViolationException(violations);
    }
    // Commit inbox, payment order and worker command intent together before Kafka acknowledgment.
    inbox.insertIfAbsent("payment-order.create-payment", eventId)
        .flatMap(inserted -> inserted
            ? payments.createPaymentOrder(command)
                .then(Mono.defer(() -> Mono.fromCallable(() -> mapper.writeValueAsString(command))
                    .flatMap(json -> outbox.append(UUID.randomUUID().toString(), command.orderId(),
                        workerCommandTopic, "StartPaymentCommand", json))))
            : Mono.<Void>empty())
        .as(transactions::transactional)
        .block();
  }
}
