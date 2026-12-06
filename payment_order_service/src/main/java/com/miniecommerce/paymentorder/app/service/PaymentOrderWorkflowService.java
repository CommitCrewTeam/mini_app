package com.miniecommerce.paymentorder.app.service;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.app.port.inbound.PaymentOrderUseCase;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderRepositoryPort;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** Intake and queries only; this service does not poll or execute payment steps. */
@Service
public class PaymentOrderWorkflowService implements PaymentOrderUseCase {
  private final PaymentOrderRepositoryPort paymentOrderRepository;

  public PaymentOrderWorkflowService(PaymentOrderRepositoryPort paymentOrderRepository) {
    this.paymentOrderRepository = paymentOrderRepository;
  }

  @FlowStep(flow = "place-order", id = "payment-order.create")
  public Mono<PaymentView> createPaymentOrder(PaymentCommand command) {
    return paymentOrderRepository
        .createIfAbsent(command, PaymentStatus.PENDING)
        .map(PaymentOrderRecord::toPaymentView);
  }

  @FlowStep(flow = "place-order", id = "payment-order.find")
  public Mono<PaymentView> findByOrderId(String orderId) {
    return paymentOrderRepository.findByOrderId(orderId).map(PaymentOrderRecord::toPaymentView);
  }
}
