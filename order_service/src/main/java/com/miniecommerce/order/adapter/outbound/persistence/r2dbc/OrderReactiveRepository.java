package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import java.util.List;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderEntity;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface OrderReactiveRepository extends Repository<OrderEntity, Long> {
    Mono<OrderEntity> findById(Long id);

    /**
     * Replay lookup for the Idempotency-Key header; unique partial index backs this.
     */
    Mono<OrderEntity> findByIdempotencyKey(String idempotencyKey);

    // Return the database-generated ID before publishing events or saving items.
    @Query("""
            INSERT INTO orders (customer_id, status, shipping_fee, total_amount, created_at, updated_at,
                                saga_step_fail, idempotency_key)
            VALUES (:#{[0].customerId}, :#{[0].status}, :#{[0].shippingFee},
                    :#{[0].totalAmount}, :#{[0].createdAt}, :#{[0].updatedAt}, :#{[0].sagaStepFail},
                    :#{[0].idempotencyKey})
            ON CONFLICT (idempotency_key) WHERE idempotency_key IS NOT NULL DO NOTHING
            RETURNING *
            """)
    Mono<OrderEntity> insert(OrderEntity order);

    @Modifying
    @Query("""
            UPDATE orders SET status=:status, updated_at=CURRENT_TIMESTAMP
            WHERE id=:id AND status IN (:previousStatuses)
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "Expected order statuses gate the transition atomically; PENDING -> PAYMENT_PROCESSING claims payment creation once.")
    Mono<Long> updateStatusIfIn(Long id, String status, List<String> previousStatuses);

    @Modifying
    @Query("""
            UPDATE orders SET status=:status, error=:error,
                payment_order_saga_state=:paymentOrderSagaState, updated_at=CURRENT_TIMESTAMP
            WHERE id=:id AND status IN (:previousStatuses)
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "Only PAYMENT_PROCESSING accepts a payment result; a cancelled or already advanced order cannot be moved by a late reply.")
    Mono<Long> updatePaymentResultIfIn(Long id, String status, String error,
                                       String paymentOrderSagaState, List<String> previousStatuses);

    @Modifying
    @Query("""
            UPDATE orders SET status=:status, error=:error,
                shipping_saga_state=:shippingSagaState, updated_at=CURRENT_TIMESTAMP
            WHERE id=:id AND status IN (:previousStatuses)
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "Expected order statuses gate shipment completion so a stale reply cannot overwrite a later business state.")
    Mono<Long> updateShipmentResultIfIn(Long id, String status, String error,
                                        String shippingSagaState, List<String> previousStatuses);

    @Modifying
    @Query("""
            UPDATE orders SET status=:status, error=:error, updated_at=CURRENT_TIMESTAMP
            WHERE id=:id AND status IN (:previousStatuses)
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "Cancellation is allowed only from the supplied open states; the status predicate protects orders that have already advanced.")
    Mono<Long> updateStatusAndErrorIfIn(Long id, String status, String error, List<String> previousStatuses);

    @Modifying
    @Query("""
            UPDATE orders SET error=:error, updated_at=CURRENT_TIMESTAMP
            WHERE id=:id
            """)
    Mono<Long> updateError(Long id, String error);

    @Modifying
    @Query("""
            UPDATE orders SET error=NULL, updated_at=CURRENT_TIMESTAMP
            WHERE id=:id AND error IS NOT NULL
            """)
    Mono<Long> clearError(Long id);

    @Query("""
            SELECT id FROM orders
            WHERE batch_id = :batchId AND status = 'PENDING'
            ORDER BY id
            """)
    Flux<Long> findPendingIdsByBatchId(Long batchId);
}
