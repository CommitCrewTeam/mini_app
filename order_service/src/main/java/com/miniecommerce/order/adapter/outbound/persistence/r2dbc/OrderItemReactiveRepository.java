package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderItemEntity;

import java.util.List;

import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.Flux;

public interface OrderItemReactiveRepository
        extends ReactiveCrudRepository<OrderItemEntity, Long> {
    Flux<OrderItemEntity> findByOrderIdOrderById(Long orderId);

    /**
     * All items of one list page, fetched in one round trip.
     */
    Flux<OrderItemEntity> findByOrderIdIn(List<Long> orderIds);
}
