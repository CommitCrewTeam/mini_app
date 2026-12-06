package com.miniecommerce.paymentworker.adapter.outbound.rest;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentPartnerPort;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** Temporary local bypass: no external payment is submitted or queried. */
@Component
public class SkippedPaymentPartnerAdapter implements PaymentPartnerPort {
  @FlowStep(flow = "place-order", id = "partner.submit")
  public Mono<PaymentStatus> submitPayment(PaymentCommand command) {
    // Simulated success lets the internal HOLD -> POST workflow continue.
    return Mono.just(PaymentStatus.SUCCEEDED);
  }

  @FlowStep(flow = "place-order", id = "partner.query")
  public Mono<PaymentStatus> queryPaymentStatus(String orderId) {
    return Mono.just(PaymentStatus.SUCCEEDED);
  }
}
