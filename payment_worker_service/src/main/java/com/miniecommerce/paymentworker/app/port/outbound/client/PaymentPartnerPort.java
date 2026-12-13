package com.miniecommerce.paymentworker.app.port.outbound.client;

import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import reactor.core.publisher.Mono;

/**
 * Asynchronous partner calls: submit an operation, then wait for its callback.
 */
public interface PaymentPartnerPort {
    Mono<Void> requestAuthorization(PaymentAttemptRecord attempt);

    Mono<Void> requestCapture(PaymentAttemptRecord attempt);
}
