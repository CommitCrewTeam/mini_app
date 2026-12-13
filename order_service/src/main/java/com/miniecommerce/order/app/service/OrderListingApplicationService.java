package com.miniecommerce.order.app.service;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.order.app.command.ListOrdersCommand;
import com.miniecommerce.order.app.port.inbound.ListOrdersUseCase;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.OrderPojo.OrderPage;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Serves the paginated, filtered order list used by the order screen.
 */
@Service
public class OrderListingApplicationService implements ListOrdersUseCase {

    private final OrderPersistencePort orders;

    public OrderListingApplicationService(OrderPersistencePort orders) {
        this.orders = orders;
    }

    @Override
    public Mono<OrderPage> list(ListOrdersCommand command) {
        return orders.findPage(command.filters(), command.page(), command.size())
                .collectList()
                .zipWith(orders.count(command.filters()))
                .map(tuple -> OrderPage.of(
                        tuple.getT1(), command.page(), command.size(), tuple.getT2()));
    }

    @Override
    public Mono<OrderAggregateRoot> getOrder(Long orderId) {
        if (orderId == null || orderId <= 0) {
            return Mono.error(new AppException(ErrorCode.BAD_REQUEST, "orderId must be positive"));
        }
        return orders.findById(orderId)
                .switchIfEmpty(Mono.error(
                        new AppException(ErrorCode.NOT_FOUND, "Order not found")));
    }
}
