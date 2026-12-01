package com.miniecommerce.paymentworker.adapter.inbound.messaging;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentworker.app.port.inbound.PaymentWorkerUseCase;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentCommand;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.transaction.reactive.TransactionalOperator;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.InboxPort;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import reactor.core.publisher.Mono;
@Component
public class StartPaymentCommandListener {
  private final ObjectMapper mapper;
  private final Validator validator;
  private final PaymentWorkerUseCase payments;
  private final InboxPort inbox;
  private final TransactionalOperator tx;
  public StartPaymentCommandListener(ObjectMapper mapper, Validator validator, PaymentWorkerUseCase payments, InboxPort inbox, TransactionalOperator tx) {
    this.mapper = mapper; this.validator = validator; this.payments = payments; this.inbox = inbox; this.tx = tx;
  }
  @KafkaListener(topics = "${app.kafka.topics.worker-command:payment_worker.execute_order.command}",
      groupId = "${spring.kafka.consumer.group-id}")
  public void handle(String payload, @Header("message_id") byte[] messageId) throws Exception {
    PaymentCommand command = mapper.readValue(payload, PaymentCommand.class);
    var violations = validator.validate(command);
    if (!violations.isEmpty()) throw new ConstraintViolationException(violations);
    UUID eventId = UUID.fromString(new String(messageId, StandardCharsets.UTF_8));
    inbox.insertIfAbsent("payment-worker.start", eventId)
        .flatMap(inserted -> inserted ? payments.createPaymentAttempt(command).then() : Mono.<Void>empty())
        .as(tx::transactional).block();
  }
}
