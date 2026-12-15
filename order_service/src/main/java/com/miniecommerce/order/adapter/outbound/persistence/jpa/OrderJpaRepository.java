package com.miniecommerce.order.adapter.outbound.persistence.jpa;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface OrderJpaRepository extends JpaRepository<OrderJpaEntity, Long> {

    /**
     * CAS advance used after inventory RESERVED a batch order.
     */
    @Modifying
    @Transactional
    @Query("""
            UPDATE OrderJpaEntity o
            SET o.status = 'PAYMENT_PROCESSING', o.updatedAt = CURRENT_TIMESTAMP
            WHERE o.id = :id AND o.status = 'PENDING'
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "PENDING -> PAYMENT_PROCESSING atomically claims the batch order's payment step; competing advances update no row.")
    int advanceToPaymentProcessing(@Param("id") Long id);

    @Modifying
    @Transactional
    @Query("""
            UPDATE OrderJpaEntity o
            SET o.status = 'CANCELLED', o.error = :error, o.updatedAt = CURRENT_TIMESTAMP
            WHERE o.id = :id
              AND o.status IN ('PENDING', 'PAYMENT_PROCESSING')
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "Only PENDING or PAYMENT_PROCESSING orders may be cancelled here; later states are protected by the database predicate.")
    int cancel(@Param("id") Long id, @Param("error") String error);
}
