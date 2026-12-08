package com.miniecommerce.paymentorder.app.port.outbound.persistence;

import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import reactor.core.publisher.*;

public interface PaymentOrderRepositoryPort {
  Mono<Void> applyWorkerStatus(com.miniecommerce.paymentorder.domain.event.PaymentStatusChanged event);
  Mono<Void> markForRetry(Long id);

  Mono<PaymentOrderRecord> createIfAbsent(PaymentCommand command, PaymentStatus initial);

  Mono<PaymentOrderRecord> findByOrderId(Long id);

  Flux<PaymentOrderRecord> findPendingPaymentOrders();

  Mono<Void> updatePaymentState(Long id, PaymentStatus status, String holdId, String ledgerTxnId);
}
