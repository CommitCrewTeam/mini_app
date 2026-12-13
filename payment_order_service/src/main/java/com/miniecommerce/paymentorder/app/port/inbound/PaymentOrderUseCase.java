package com.miniecommerce.paymentorder.app.port.inbound;

import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import reactor.core.publisher.Mono;

public interface PaymentOrderUseCase {
    Mono<PaymentView> createPaymentOrder(PaymentCommand command);

    Mono<PaymentView> findByOrderId(Long id);
}
