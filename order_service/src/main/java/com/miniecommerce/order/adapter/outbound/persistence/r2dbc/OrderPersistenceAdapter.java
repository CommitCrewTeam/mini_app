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
        .flatMap(saved -> Flux.fromIterable(order.getItems())
            .concatMap(item -> items.save(mapper.toEntity(saved.id(), item)))
            .then(Mono.fromSupplier(() -> mapper.toDomain(saved, order.getItems()))));
  }

  @Override
  public Mono<OrderAggregateRoot> findById(Long id) {
    return orders.findById(id)
        .flatMap(row -> items.findByOrderIdOrderById(id)
            .map(mapper::toDomain)
            .collectList()
            .map(orderItems -> mapper.toDomain(row, orderItems)));
  }
  @Override
  public Mono<Long> updateStatusIfIn(Long id, OrderStatus status, List<OrderStatus> previousStatuses) {
    return orders.updateStatusIfIn(id, status.name(), previousStatuses.stream().map(Enum::name).toList());
  }

  @Override
  public Mono<Long> updateStatusAndErrorIfIn(
      Long id, OrderStatus status, String error, List<OrderStatus> previousStatuses) {
    return orders.updateStatusAndErrorIfIn(
        id, status.name(), error, previousStatuses.stream().map(Enum::name).toList());
  }

  @Override
  public Mono<Long> updateError(Long id, String error) {
    return orders.updateError(id, error);
  }

  @Override
  public Mono<Long> clearError(Long id) {
    return orders.clearError(id);
  }

  @Override
  public Flux<Long> findPendingOrderIdsByBatchId(Long batchId) {
    return orders.findPendingIdsByBatchId(batchId);
  }
}
