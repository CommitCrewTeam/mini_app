package com.miniecommerce.order.app.port.outbound;

import com.miniecommerce.order.domain.PaymentOption;

import java.util.List;

public interface PaymentMethodPort {

    reactor.core.publisher.Mono<List<PaymentOption>> findActive();
}