package com.miniecommerce.order.app.port.outbound;

import com.miniecommerce.order.domain.OrderAggregateRoot;

public interface SaveOrderPort {

    reactor.core.publisher.Mono<OrderAggregateRoot> save(OrderAggregateRoot order);
}
