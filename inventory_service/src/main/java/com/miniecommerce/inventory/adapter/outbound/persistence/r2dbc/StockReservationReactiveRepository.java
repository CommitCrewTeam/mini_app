package com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc.entity.StockReservationEntity;
import com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc.entity.StockReservationItemEntity;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface StockReservationReactiveRepository
        extends ReactiveCrudRepository<StockReservationEntity, String> {

    @Query(
            """
                    INSERT INTO stock_reservation(order_id, message_id, fingerprint, status)
                    VALUES (:orderId, :messageId, :fingerprint, 'PROCESSING')
                    ON CONFLICT (order_id) DO NOTHING
                    RETURNING order_id, message_id, fingerprint, status
                    """)
    Mono<StockReservationEntity> insertIfAbsent(
            @Param("orderId") String orderId,
            @Param("messageId") String messageId,
            @Param("fingerprint") String fingerprint);

    @Modifying
    @Query(
            """
                    INSERT INTO stock_reservation_item(order_id, phone_id, quantity)
                    VALUES (:orderId, :phoneId, :quantity)
                    """)
    Mono<Void> addItem(
            @Param("orderId") String orderId,
            @Param("phoneId") long phoneId,
            @Param("quantity") int quantity);

    @Modifying
    @Query("UPDATE stock_reservation SET status = :status WHERE order_id = :orderId")
    Mono<Void> updateStatus(@Param("orderId") String orderId, @Param("status") String status);

    /**
     * Only moves the reservation when it is still in the expected state.
     */
    @Modifying
    @Query(
            """
                    UPDATE stock_reservation
                    SET status = :nextStatus
                    WHERE order_id = :orderId AND status = :expectedStatus
                    """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "RESERVED can be claimed for COMMITTED or RELEASED only once; the release path restocks only when this guarded transition succeeds.")
    Mono<Long> updateStatusIf(
            @Param("orderId") String orderId,
            @Param("expectedStatus") String expectedStatus,
            @Param("nextStatus") String nextStatus);

    /**
     * Ordered by phone id so release locks rows in a stable order.
     */
    @Query(
            """
                    SELECT order_id, phone_id, quantity
                    FROM stock_reservation_item
                    WHERE order_id = :orderId
                    ORDER BY phone_id
                    """)
    Flux<StockReservationItemEntity> findItems(@Param("orderId") String orderId);
}
