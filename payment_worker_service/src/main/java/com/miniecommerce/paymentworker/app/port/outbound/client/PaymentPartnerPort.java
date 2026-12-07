package com.miniecommerce.paymentworker.app.port.outbound.client;

import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentCommand;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentStatus;
import reactor.core.publisher.Mono;

/** Asynchronous partner calls: submit an operation, then wait for its callback. */
public interface PaymentPartnerPort {
  Mono<Void> requestAuthorization(PaymentAttemptRecord attempt);

  Mono<Void> requestCapture(PaymentAttemptRecord attempt);

  /**
   * Legacy synchronous adapter methods. Kept only so the previous unit test sources still
   * compile; the saga no longer calls them.
   */
  @Deprecated(forRemoval = true)
  default Mono<PaymentStatus> submitPayment(PaymentCommand command) {
    return Mono.just(PaymentStatus.UNKNOWN);
  }

  @Deprecated(forRemoval = true)
  default Mono<PaymentStatus> queryPaymentStatus(String orderId) {
    return Mono.just(PaymentStatus.UNKNOWN);
  }
}
