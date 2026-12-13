package com.miniecommerce.paymentorder.app.port.inbound;

import com.miniecommerce.paymentorder.domain.PaymentMethod;
import reactor.core.publisher.Flux;

public interface PaymentMethodUseCase {
    Flux<PaymentMethod> findActive();
}
