package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderBatchImportEntity;

import java.util.List;

import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.*;

public interface OrderBatchImportReactiveRepository extends ReactiveCrudRepository<OrderBatchImportEntity, Long> {
    @Query("""
            INSERT INTO order_batch_import (name, status, created_at, updated_at)
            VALUES (:name, :status, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            RETURNING id, name, status, error, created_at, updated_at
            """)
    Mono<OrderBatchImportEntity> insert(String name, String status);

    @Query("SELECT * FROM order_batch_import ORDER BY id DESC LIMIT :size OFFSET :offset")
    Flux<OrderBatchImportEntity> findPage(int size, int offset);

    @Modifying
    @Query("""
            UPDATE order_batch_import SET status = :nextStatus, updated_at = CURRENT_TIMESTAMP
            WHERE id = :id AND status IN (:statuses)
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "PENDING/APPROVE_FAILED -> APPROVE_IN_PROGRESS claims batch approval before job submission, blocking another approval while it is running.")
    Mono<Boolean> writeStatusIfStatusIn(Long id, List<String> statuses, String nextStatus);
}
