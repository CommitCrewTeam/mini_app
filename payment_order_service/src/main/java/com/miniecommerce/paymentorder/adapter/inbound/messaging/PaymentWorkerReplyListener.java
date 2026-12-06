package com.miniecommerce.paymentorder.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.InboxPort;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderRepositoryPort;
import com.miniecommerce.paymentorder.domain.event.PaymentStatusChanged;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Component
public class PaymentWorkerReplyListener {
  private final ObjectMapper mapper;
  private final InboxPort inbox;
  private final PaymentOrderRepositoryPort payments;
  private final TransactionalOperator tx;
  public PaymentWorkerReplyListener(ObjectMapper mapper, InboxPort inbox,
      PaymentOrderRepositoryPort payments, TransactionalOperator tx) {
    this.mapper = mapper; this.inbox = inbox; this.payments = payments; this.tx = tx;
  }
  @KafkaListener(topics = "${app.kafka.topics.worker-reply:payment_worker.execute_order.reply}",
      groupId = "${spring.kafka.consumer.group-id}")
  public void handle(String payload, @Header("message_id") byte[] messageId) throws Exception {
    UUID id = UUID.fromString(new String(messageId, StandardCharsets.UTF_8));
    PaymentStatusChanged reply = mapper.readValue(payload, PaymentStatusChanged.class);
    if (reply.paymentOrderId() == null || reply.paymentOrderId().isBlank() || reply.sagaVersion() < 1
        || reply.sagaState() == null || reply.sagaState().isBlank()
        || reply.status() == null || !java.util.Set.of("PROCESSING", "UNKNOWN", "SUCCEEDED", "FAILED").contains(reply.status())) {
      throw new IllegalArgumentException("Invalid PaymentStatusChanged event");
    }
    inbox.insertIfAbsent("payment-order.worker-reply", id)
        .flatMap(inserted -> !inserted ? Mono.empty()
            : payments.findByOrderId(reply.paymentOrderId())
                .switchIfEmpty(Mono.error(new IllegalStateException("Reply has no payment order: " + reply.paymentOrderId())))
                .flatMap(order -> payments.applyWorkerStatus(reply)))
        .as(tx::transactional).block();
  }
}
