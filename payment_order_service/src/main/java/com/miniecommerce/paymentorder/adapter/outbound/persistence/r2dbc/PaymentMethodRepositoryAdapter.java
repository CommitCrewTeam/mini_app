package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper.PaymentMethodPersistenceMapper;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentMethodRepositoryPort;
import com.miniecommerce.paymentorder.domain.PaymentMethod;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;

@Repository
public class PaymentMethodRepositoryAdapter implements PaymentMethodRepositoryPort {
    private final PaymentMethodReactiveRepository repository;
    private final PaymentMethodPersistenceMapper mapper;

    public PaymentMethodRepositoryAdapter(PaymentMethodReactiveRepository repository, PaymentMethodPersistenceMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    public Flux<PaymentMethod> findActive() {
        return repository.findByActiveTrueOrderById().map(mapper::toDomain);
    }
}
