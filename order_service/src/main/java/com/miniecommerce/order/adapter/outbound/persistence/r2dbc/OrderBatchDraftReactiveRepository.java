package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderBatchDraftEntity;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.reactive.ReactiveCrudRepository;
import reactor.core.publisher.*;

public interface OrderBatchDraftReactiveRepository extends ReactiveCrudRepository<OrderBatchDraftEntity, Long> {
    @Query("SELECT * FROM order_batch_draft WHERE batch_id = :batchId ORDER BY id LIMIT :size OFFSET :offset")
    Flux<OrderBatchDraftEntity> findPage(Long batchId, int size, int offset);

    Mono<Long> countByBatchId(Long batchId);
}
