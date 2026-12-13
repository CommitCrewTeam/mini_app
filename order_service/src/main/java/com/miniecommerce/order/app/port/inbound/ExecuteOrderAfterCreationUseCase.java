package com.miniecommerce.order.app.port.inbound;

import com.miniecommerce.order.domain.OrderAggregateRoot;
import reactor.core.publisher.Mono;

/**
 * Runs the post-creation place_order step (stock reservation + payment) for one order.
 */
public interface ExecuteOrderAfterCreationUseCase {

    Mono<OrderAggregateRoot> execute(Long orderId);
}