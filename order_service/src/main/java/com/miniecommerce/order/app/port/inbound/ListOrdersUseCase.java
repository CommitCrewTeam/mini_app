package com.miniecommerce.order.app.port.inbound;

import com.miniecommerce.order.app.command.ListOrdersCommand;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.OrderPojo.OrderPage;
import reactor.core.publisher.Mono;

/**
 * Read side of the order aggregate for the order list screen.
 */
public interface ListOrdersUseCase {

    Mono<OrderPage> list(ListOrdersCommand command);

    Mono<OrderAggregateRoot> getOrder(Long orderId);
}
