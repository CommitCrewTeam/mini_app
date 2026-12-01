package com.miniecommerce.order.app.port.outbound.persistence;

import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.OrderStatus;
import java.util.List;
import reactor.core.publisher.Mono;

public interface OrderPersistencePort {

  Mono<OrderAggregateRoot> save(OrderAggregateRoot order);

  Mono<OrderAggregateRoot> findById(String orderId);

  Mono<Long> updateStatusIfIn(String id, OrderStatus status, List<OrderStatus> previousStatuses);
}
