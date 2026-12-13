package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentMethodEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

public interface PaymentMethodReactiveRepository extends ReactiveCrudRepository<PaymentMethodEntity, Long> {
    Flux<PaymentMethodEntity> findByActiveTrueOrderById();
}
