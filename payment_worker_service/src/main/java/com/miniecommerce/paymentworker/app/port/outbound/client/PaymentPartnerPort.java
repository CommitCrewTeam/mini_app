package com.miniecommerce.paymentworker.app.port.outbound.client;

import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import reactor.core.publisher.Mono;

public interface PaymentPartnerPort {
  Mono<PaymentStatus> submitPayment(PaymentCommand command);

  Mono<PaymentStatus> queryPaymentStatus(String orderId);
}
