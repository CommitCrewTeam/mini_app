package com.miniecommerce.paymentworker.app.port.inbound;

import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import reactor.core.publisher.Mono;

public interface PaymentWorkerUseCase {
    Mono<PaymentView> createPaymentAttempt(PaymentCommand command);

    Mono<PaymentView> findByOrderId(String id);

    Mono<Void> applyPartnerCallback(String orderId, String operation, String result);
}
