package com.miniecommerce.order.adapter.outbound.persistence.jpa;

import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface OrderJpaRepository extends JpaRepository<OrderJpaEntity, Long> {

    /** CAS advance used after inventory RESERVED a batch order. */
    @Modifying
    @Transactional
    @Query("""
            UPDATE OrderJpaEntity o
            SET o.status = 'PAYMENT_PROCESSING', o.updatedAt = CURRENT_TIMESTAMP
            WHERE o.id = :id AND o.status = 'PENDING'
            """)
    int advanceToPaymentProcessing(@Param("id") Long id);

    @Modifying
    @Transactional
    @Query("""
            UPDATE OrderJpaEntity o
            SET o.status = 'CANCELLED', o.error = :error, o.updatedAt = CURRENT_TIMESTAMP
            WHERE o.id = :id
              AND o.status IN ('PENDING', 'AWAITING_PAYMENT', 'PAYMENT_PROCESSING')
            """)
    int cancel(@Param("id") Long id, @Param("error") String error);
}
