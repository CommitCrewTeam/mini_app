package com.miniecommerce.paymentorder.app.service;

import com.miniecommerce.paymentorder.app.port.inbound.PaymentMethodUseCase;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentMethodRepositoryPort;
import com.miniecommerce.paymentorder.domain.PaymentMethod;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

@Service
public class PaymentMethodService implements PaymentMethodUseCase {
    private final PaymentMethodRepositoryPort methods;

    public PaymentMethodService(PaymentMethodRepositoryPort methods) {
        this.methods = methods;
    }

    public Flux<PaymentMethod> findActive() {
        return methods.findActive();
    }
}
