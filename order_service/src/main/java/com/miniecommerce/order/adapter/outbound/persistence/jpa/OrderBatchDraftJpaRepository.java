package com.miniecommerce.order.adapter.outbound.persistence.jpa;

import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderBatchDraftJpaEntity;

import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderBatchDraftJpaRepository extends JpaRepository<OrderBatchDraftJpaEntity, Long> {

    /**
     * Keyset page ordered by id so paging stays stable while the writer flips rows to APPROVED.
     */
    List<OrderBatchDraftJpaEntity> findByBatchIdAndIdGreaterThanOrderByIdAsc(
            Long batchId, long afterId, Pageable pageable);
}
