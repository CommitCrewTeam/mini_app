package com.miniecommerce.paymentworker.app.port.outbound.persistence;

import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import reactor.core.publisher.*;

public interface PaymentAttemptRepositoryPort {
    Mono<Boolean> transition(String id, PaymentStatus expected, long expectedVersion, PaymentStatus next, String hold, String txn);

    Mono<Void> markForRetry(String id);


    Mono<PaymentAttemptRecord> createIfAbsent(PaymentCommand command, PaymentStatus initial);

    Mono<PaymentAttemptRecord> findByOrderId(String id);

    Flux<PaymentAttemptRecord> findUnfinishedPaymentAttempts();

}
