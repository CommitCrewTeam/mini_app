package com.miniecommerce.paymentorder.app.port.outbound.persistence;

import com.miniecommerce.paymentorder.domain.PaymentMethod;
import reactor.core.publisher.Flux;

public interface PaymentMethodRepositoryPort {
    Flux<PaymentMethod> findActive();
}
