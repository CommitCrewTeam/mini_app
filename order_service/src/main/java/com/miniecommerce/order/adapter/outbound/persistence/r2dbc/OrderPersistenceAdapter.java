package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.query.Filter;
import com.miniecommerce.common.query.FilterConverter;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderEntity;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderItemEntity;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper.OrderPersistenceMapper;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.OrderPojo.OrderListItem;
import com.miniecommerce.order.domain.OrderStatus;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import com.miniecommerce.order.domain.OrderAggregateRoot;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.r2dbc.core.R2dbcEntityOperations;
import org.springframework.data.relational.core.query.Criteria;
import org.springframework.data.relational.core.query.Query;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class OrderPersistenceAdapter implements OrderPersistencePort {
    /**
     * Filterable fields of the order list. createdAt/updatedAt are TIMESTAMP columns, so the
     * OffsetDateTime values sent by the client are compared through the database session zone.
     */
    private static final Map<String, Class<?>> FIELD_TYPES = Map.of(
            "id", Long.class,
            "customerId", Long.class,
            "status", String.class,
            "batchId", Long.class,
            "shippingFee", Long.class,
            "totalAmount", Long.class,
            "error", String.class,
            "createdAt", OffsetDateTime.class,
            "updatedAt", OffsetDateTime.class);

    private final OrderReactiveRepository orders;
    private final OrderItemReactiveRepository items;
    private final OrderPersistenceMapper mapper;
    private final R2dbcEntityOperations entityOperations;

    public OrderPersistenceAdapter(OrderReactiveRepository orders, OrderItemReactiveRepository items,
                                   OrderPersistenceMapper mapper, R2dbcEntityOperations entityOperations) {
        this.orders = orders;
        this.items = items;
        this.mapper = mapper;
        this.entityOperations = entityOperations;
    }

    @Override
    public Mono<OrderAggregateRoot> save(OrderAggregateRoot order, String idempotencyKey) {
        return orders
                .insert(mapper.toEntity(order, idempotencyKey))
                .flatMap(
                        saved ->
                                Flux.fromIterable(order.getItems())
                                        .concatMap(item -> items.save(mapper.toEntity(saved.id(), item)))
                                        .then(Mono.fromSupplier(() -> mapper.toDomain(saved, order.getItems()))))
                // Lost a same-key race: return the order the winner created, items included.
                .onErrorResume(
                        DuplicateKeyException.class,
                        duplicate ->
                                idempotencyKey == null
                                        ? Mono.error(duplicate)
                                        : findByIdempotencyKey(idempotencyKey).switchIfEmpty(Mono.error(duplicate)));
    }

    @Override
    public Mono<OrderAggregateRoot> findById(Long id) {
        return findByIdRow(id)
                .flatMap(row -> items.findByOrderIdOrderById(id)
                        .map(mapper::toDomain)
                        .collectList()
                        .map(orderItems -> mapper.toDomain(row, orderItems)));
    }

    @Override
    public Mono<OrderAggregateRoot> findByIdempotencyKey(String idempotencyKey) {
        return orders.findByIdempotencyKey(idempotencyKey)
                .flatMap(row -> items.findByOrderIdOrderById(row.id())
                        .map(mapper::toDomain)
                        .collectList()
                        .map(orderItems -> mapper.toDomain(row, orderItems)));
    }

    private Mono<OrderEntity> findByIdRow(Long id) {
        return orders.findById(id);
    }

    @Override
    public Flux<OrderListItem> findPage(List<Filter> filters, int page, int size) {
        Query query = matching(filters)
                .sort(Sort.by(Sort.Order.desc("updatedAt"), Sort.Order.desc("id")))
                .with(PageRequest.of(page, size));
        return entityOperations.select(query, OrderEntity.class)
                .collectList()
                .flatMapMany(rows -> {
                    List<Long> orderIds = rows.stream().map(OrderEntity::id).toList();
                    if (orderIds.isEmpty()) {
                        return Flux.empty();
                    }
                    return items.findByOrderIdIn(orderIds)
                            .collectList()
                            .flatMapMany(itemRows -> {
                                Map<Long, List<OrderItemEntity>> byOrder = itemRows.stream()
                                        .collect(Collectors.groupingBy(OrderItemEntity::orderId));
                                return Flux.fromIterable(rows)
                                        .map(row -> mapper.toListItem(row,
                                                byOrder.getOrDefault(row.id(), List.of())));
                            });
                });
    }

    @Override
    public Mono<Long> count(List<Filter> filters) {
        return entityOperations.count(matching(filters), OrderEntity.class);
    }

    /**
     * Spring Data builds the WHERE clause from Criteria; no hand-written SQL here.
     */
    private Query matching(List<Filter> filters) {
        if (filters == null || filters.isEmpty()) return Query.empty();
        return Query.query(Criteria.from(filters.stream()
                .map(filter -> FilterConverter.convertFilterToCriteria(filter, FIELD_TYPES))
                .toList()));
    }

    @Override
    public Mono<Long> updateStatusIfIn(Long id, OrderStatus status, List<OrderStatus> previousStatuses) {
        return orders.updateStatusIfIn(id, status.name(), previousStatuses.stream().map(Enum::name).toList());
    }

    @Override
    public Mono<Long> updatePaymentResultIfIn(
            Long id, OrderStatus status, String error, String paymentOrderSagaState, List<OrderStatus> previousStatuses) {
        return orders.updatePaymentResultIfIn(
                id, status.name(), error, paymentOrderSagaState, previousStatuses.stream().map(Enum::name).toList());
    }

    @Override
    public Mono<Long> updateShipmentResultIfIn(
            Long id, OrderStatus status, String error, String shippingSagaState, List<OrderStatus> previousStatuses) {
        return orders.updateShipmentResultIfIn(
                id, status.name(), error, shippingSagaState, previousStatuses.stream().map(Enum::name).toList());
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
