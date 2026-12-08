package com.miniecommerce.order.app.port.outbound.persistence;

import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.OrderStatus;
import java.util.List;
import reactor.core.publisher.Mono;

public interface OrderPersistencePort {

  Mono<OrderAggregateRoot> save(OrderAggregateRoot order);

  Mono<OrderAggregateRoot> findById(Long orderId);

  Mono<Long> updateStatusIfIn(Long id, OrderStatus status, List<OrderStatus> previousStatuses);
}
