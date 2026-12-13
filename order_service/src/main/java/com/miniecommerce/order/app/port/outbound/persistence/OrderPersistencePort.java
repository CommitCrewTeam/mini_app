package com.miniecommerce.order.app.port.outbound.persistence;

import com.miniecommerce.common.query.Filter;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.OrderPojo.OrderListItem;
import com.miniecommerce.order.domain.OrderStatus;

import java.util.List;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface OrderPersistencePort {

    Mono<OrderAggregateRoot> save(OrderAggregateRoot order, String idempotencyKey);

    Mono<OrderAggregateRoot> findById(Long orderId);

    /**
     * Returns the order previously created under the same Idempotency-Key, if any.
     */
    Mono<OrderAggregateRoot> findByIdempotencyKey(String idempotencyKey);

    /**
     * Keyset-free paged read for the order list screen; rows come with their items.
     */
    Flux<OrderListItem> findPage(List<Filter> filters, int page, int size);

    Mono<Long> count(List<Filter> filters);

    Mono<Long> updateStatusIfIn(Long id, OrderStatus status, List<OrderStatus> previousStatuses);

    /**
     * Applies the payment_order reply: moves the order and stores payment_order's own state.
     */
    Mono<Long> updatePaymentResultIfIn(
            Long id, OrderStatus status, String error, String paymentOrderSagaState, List<OrderStatus> previousStatuses);

    /**
     * Applies the shipping reply: moves the order and stores shipping's own state.
     */
    Mono<Long> updateShipmentResultIfIn(
            Long id, OrderStatus status, String error, String shippingSagaState, List<OrderStatus> previousStatuses);

    /**
     * Moves the order and stores the saga step failure on the same row.
     */
    Mono<Long> updateStatusAndErrorIfIn(Long id, OrderStatus status, String error, List<OrderStatus> previousStatuses);

    /**
     * Records a later step failure without moving an order that is already terminal.
     */
    Mono<Long> updateError(Long id, String error);

    Mono<Long> clearError(Long id);

    /**
     * Returns ids of orders created from the given batch import that are still {@code PENDING}.
     * These are the orders whose post-commit place_order work (stock reservation and payment) has
     * not completed yet, so an operator can retry them manually.
     */
    Flux<Long> findPendingOrderIdsByBatchId(Long batchId);
}
