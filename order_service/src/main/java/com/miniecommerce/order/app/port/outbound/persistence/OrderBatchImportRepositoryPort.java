package com.miniecommerce.order.app.port.outbound.persistence;

import com.miniecommerce.order.domain.OrderBatchDraft;
import com.miniecommerce.order.domain.OrderBatchImport;
import com.miniecommerce.order.domain.enums.OrderBatchImportStatus;

import java.util.List;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface OrderBatchImportRepositoryPort {
    Mono<OrderBatchImport> save(OrderBatchImport batchImport);

    Mono<OrderBatchImport> findById(Long id);

    Flux<OrderBatchImport> findPage(int page, int size);

    Mono<Long> count();

    Mono<Boolean> writeStatusIfStatusIn(Long id, List<OrderBatchImportStatus> allowedStatuses,
                                        OrderBatchImportStatus nextStatus);

    Flux<OrderBatchDraft> findDraftsByBatchId(Long batchId, int page, int size);

    Mono<Long> countDraftsByBatchId(Long batchId);
}
