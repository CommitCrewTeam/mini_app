package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper.PaymentOrderPersistenceMapper;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderRepositoryPort;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.*;

@Repository
public class PaymentOrderRepositoryAdapter implements PaymentOrderRepositoryPort {
  private final PaymentOrderReactiveRepository repository;
  private final PaymentOrderPersistenceMapper mapper;
  public PaymentOrderRepositoryAdapter(PaymentOrderReactiveRepository repository, PaymentOrderPersistenceMapper mapper) {
    this.repository = repository;
    this.mapper = mapper;
  }
  @Override
  public Mono<Void> applyWorkerStatus(com.miniecommerce.paymentorder.domain.event.PaymentStatusChanged event) {
    return repository.applyWorkerStatus(event.paymentOrderId(), event.sagaVersion(), event.sagaState(),
        event.status(), event.ledgerHoldId(), event.ledgerTxnId());
  }

  @Override
  public Mono<PaymentOrderRecord> createIfAbsent(PaymentCommand c, PaymentStatus initial) {
    return repository.createIfAbsent(c.orderId(), c.sourceAccount(), c.amount(), c.currency(), initial.name())
        .then(findByOrderId(c.orderId()))
        .flatMap(row -> row.command().equals(c) ? Mono.just(row)
            : Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency payload conflict")));
  }
  @Override
  public Mono<PaymentOrderRecord> findByOrderId(String id) {
    return repository.findById(id).map(mapper::toDomain);
  }
  @Override
  public Flux<PaymentOrderRecord> findPendingPaymentOrders() {
    return repository.findPending().map(mapper::toDomain);
  }
  @Override
  public Mono<Void> updatePaymentState(String id, PaymentStatus status, String hold, String txn) {
    return repository.updatePaymentState(id, status.name(), hold == null ? "" : hold, txn == null ? "" : txn);
  }
  @Override
  public Mono<Void> markForRetry(String id) {
    return repository.markForRetry(id);
  }
}
