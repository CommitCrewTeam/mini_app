package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper.OrderBatchPersistenceMapper;
import com.miniecommerce.order.app.port.outbound.persistence.OrderBatchImportRepositoryPort;
import com.miniecommerce.order.domain.OrderBatchDraft;
import com.miniecommerce.order.domain.OrderBatchImport;
import com.miniecommerce.order.domain.enums.OrderBatchImportStatus;

import java.util.List;

import org.springframework.stereotype.Repository;
import reactor.core.publisher.*;

@Repository
public class OrderBatchImportRepositoryAdapter implements OrderBatchImportRepositoryPort {
    private final OrderBatchImportReactiveRepository batches;
    private final OrderBatchDraftReactiveRepository drafts;
    private final OrderBatchPersistenceMapper mapper;

    public OrderBatchImportRepositoryAdapter(OrderBatchImportReactiveRepository batches,
                                             OrderBatchDraftReactiveRepository drafts, OrderBatchPersistenceMapper mapper) {
        this.batches = batches;
        this.drafts = drafts;
        this.mapper = mapper;
    }

    @Override
    public Mono<OrderBatchImport> save(OrderBatchImport batch) {
        return batches.insert(batch.getName(), batch.getStatus().name()).map(mapper::toDomain);
    }

    @Override
    public Mono<OrderBatchImport> findById(Long id) {
        return batches.findById(id).map(mapper::toDomain);
    }

    @Override
    public Flux<OrderBatchImport> findPage(int page, int size) {
        return batches.findPage(size, page * size).map(mapper::toDomain);
    }

    @Override
    public Mono<Long> count() {
        return batches.count();
    }

    @Override
    public Mono<Boolean> writeStatusIfStatusIn(Long id, List<OrderBatchImportStatus> allowedStatuses,
                                               OrderBatchImportStatus nextStatus) {
        return batches.writeStatusIfStatusIn(id, allowedStatuses.stream().map(Enum::name).toList(), nextStatus.name());
    }

    @Override
    public Flux<OrderBatchDraft> findDraftsByBatchId(Long batchId, int page, int size) {
        return drafts.findPage(batchId, size, page * size).map(mapper::toDomain);
    }

    @Override
    public Mono<Long> countDraftsByBatchId(Long batchId) {
        return drafts.countByBatchId(batchId);
    }
}
