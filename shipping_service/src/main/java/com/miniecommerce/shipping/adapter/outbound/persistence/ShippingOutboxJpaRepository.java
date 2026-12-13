package com.miniecommerce.shipping.adapter.outbound.persistence;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.time.OffsetDateTime;
import java.util.List;

public interface ShippingOutboxJpaRepository extends JpaRepository<ShippingOutboxJpaEntity, String> {

    @Query(value = """
            SELECT * FROM shipping_outbox
            WHERE status = 'PENDING' AND next_attempt_at <= :now
            ORDER BY next_attempt_at, created_at
            LIMIT :limit
            FOR UPDATE SKIP LOCKED
            """, nativeQuery = true)
    List<ShippingOutboxJpaEntity> claimPendingBatch(OffsetDateTime now, int limit);
}
