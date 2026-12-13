package com.miniecommerce.paymentworker.app.port.outbound.client;

import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import reactor.core.publisher.Mono;

public interface PaymentTransactionPort {
    Mono<PaymentView> createTransaction(PaymentCommand command);

    Mono<PaymentView> findByOrderId(String id);

    Mono<PaymentView> requestPosting(String id);

    Mono<PaymentView> requestRelease(String id);
}
