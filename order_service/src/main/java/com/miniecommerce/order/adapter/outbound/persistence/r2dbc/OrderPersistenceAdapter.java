package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper.OrderPersistenceMapper;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.OrderStatus;
import java.util.List;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class OrderPersistenceAdapter implements OrderPersistencePort {
  private final OrderReactiveRepository orders;
  private final OrderItemReactiveRepository items;
  private final OrderPersistenceMapper mapper;

  public OrderPersistenceAdapter(OrderReactiveRepository orders, OrderItemReactiveRepository items,
      OrderPersistenceMapper mapper) {
    this.orders = orders;
    this.items = items;
    this.mapper = mapper;
  }

  @Override
  public Mono<OrderAggregateRoot> save(OrderAggregateRoot order) {
    return orders.insert(mapper.toEntity(order))
        .thenMany(Flux.fromIterable(order.getItems())
            .concatMap(item -> items.save(mapper.toEntity(order.getId(), item))))
        .then(Mono.just(order));
  }

  @Override
  public Mono<OrderAggregateRoot> findById(String id) {
    return orders.findById(id)
        .flatMap(row -> items.findByOrderIdOrderById(id)
            .map(mapper::toDomain)
            .collectList()
            .map(orderItems -> mapper.toDomain(row, orderItems)));
  }
  @Override
  public Mono<Long> updateStatusIfIn(String id, OrderStatus status, List<OrderStatus> previousStatuses) {
    return orders.updateStatusIfIn(id, status.name(), previousStatuses.stream().map(Enum::name).toList());
  }
}
