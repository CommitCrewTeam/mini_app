package com.miniecommerce.order.adapter.outbound.persistence.jpa;

import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderBatchImportJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface OrderBatchImportJpaRepository extends JpaRepository<OrderBatchImportJpaEntity, Long> {

    /** CAS transition used by both the upload and the approval job result writers. */
    @Modifying
    @Transactional
    @Query("""
            UPDATE OrderBatchImportJpaEntity i
            SET i.status = :target, i.updatedAt = CURRENT_TIMESTAMP
            WHERE i.id = :id AND i.status = :from
            """)
    int transitionStatus(@Param("id") Long id, @Param("from") String from, @Param("target") String target);
}
