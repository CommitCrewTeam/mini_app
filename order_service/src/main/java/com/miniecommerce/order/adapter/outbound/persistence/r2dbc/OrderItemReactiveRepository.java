package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderItemEntity;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

public interface OrderItemReactiveRepository
    extends ReactiveCrudRepository<OrderItemEntity, Long> {
  Flux<OrderItemEntity> findByOrderIdOrderById(String orderId);
}
