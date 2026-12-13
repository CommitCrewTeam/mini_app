package com.miniecommerce.transaction.app.port.inbound;

import com.miniecommerce.transaction.domain.PaymentTransactionPojo.*;
import reactor.core.publisher.Mono;

public interface PaymentTransactionUseCase {
    Mono<PaymentView> createTransaction(PaymentCommand command);

    Mono<PaymentView> findByOrderId(String id);

    Mono<PaymentView> requestPosting(String id);

    Mono<PaymentView> requestRelease(String id);
}
