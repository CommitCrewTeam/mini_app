package com.miniecommerce.order.app.port.outbound;

import com.miniecommerce.order.domain.OrderAggregateRoot;

import java.util.Optional;

public interface LoadOrderPort {

    reactor.core.publisher.Mono<OrderAggregateRoot> findById(String orderId);
}