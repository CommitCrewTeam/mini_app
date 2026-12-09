package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.domain.SagaStepFail;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper.PaymentOrderPersistenceMapper;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderOutboxRepositoryPort;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderRepositoryPort;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import com.miniecommerce.paymentorder.domain.event.OrderPaymentResult;
import com.miniecommerce.paymentorder.domain.event.PaymentStatusChanged;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.*;

@Repository
public class PaymentOrderRepositoryAdapter implements PaymentOrderRepositoryPort {
  private static final Set<String> TERMINAL_STATUSES = Set.of("SUCCEEDED", "FAILED");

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
  public Mono<Void> applyWorkerStatus(PaymentStatusChanged event) {
    return repository
        .applyWorkerStatus(
            event.paymentOrderId(),
            event.sagaVersion(),
            event.sagaState(),
            event.status(),
            event.ledgerHoldId(),
            event.ledgerTxnId())
        .flatMap(
            updated -> {
              if (updated == 0 || !TERMINAL_STATUSES.contains(event.status())) {
                return Mono.empty();
              }
              return appendOrderPaymentResult(event);
            });
  }

  /**
   * Publishes the final result in the same transaction that updates payment_order. A stale reply
   * updates zero rows above, so it never creates a wrong result event.
   */
  private Mono<Void> appendOrderPaymentResult(PaymentStatusChanged event) {
    return Mono.fromCallable(
            () ->
                objectMapper.writeValueAsString(
                    new OrderPaymentResult(
                        event.paymentOrderId(),
                        event.status(),
                        event.sagaState(),
                        event.ledgerHoldId(),
                        event.ledgerTxnId(),
                        event.sagaVersion(), event.sagaStepFail())))
        .flatMap(
            payload ->
                outbox.append(
                    event.paymentOrderId(),
                    orderPaymentResultTopic,
                    "OrderPaymentResult",
                    payload));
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
  @Override
  public Flux<PaymentOrderRecord> findPendingPaymentOrders() {
    return repository.findPending().map(mapper::toDomain);
  }
  @Override
  public Mono<Void> updatePaymentState(Long id, PaymentStatus status, String hold, String txn) {
    return repository.updatePaymentState(id, status.name(), hold == null ? "" : hold, txn == null ? "" : txn);
  }
  @Override
  public Mono<Void> markForRetry(Long id) {
    return repository.markForRetry(id);
  }
}
