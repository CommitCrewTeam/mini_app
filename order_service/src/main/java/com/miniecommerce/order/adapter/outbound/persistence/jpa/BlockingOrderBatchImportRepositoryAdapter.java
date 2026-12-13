package com.miniecommerce.order.adapter.outbound.persistence.jpa;

import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderBatchDraftJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderItemJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.mapper.OrderBatchJpaMapper;
import com.miniecommerce.order.app.port.outbound.persistence.BlockingOrderBatchImportRepositoryPort;
import com.miniecommerce.order.domain.OrderBatchDraft;
import com.miniecommerce.order.domain.enums.OrderBatchDraftStatus;
import com.miniecommerce.order.domain.enums.OrderBatchImportStatus;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

/**
 * Blocking write side used by the Spring Batch jobs.
 *
 * <p>Approval only moves validated draft rows into the order tables: one PENDING order row and its
 * item row per draft. It does not reserve stock, create a payment command, or write an outbox
 * message. The post-creation flow (stock reservation, then payment or cancellation) runs only
 * when the batch execute endpoint is called for the import.
 */
@Repository
public class BlockingOrderBatchImportRepositoryAdapter
        implements BlockingOrderBatchImportRepositoryPort {

    private final OrderJpaRepository orderRepository;
    private final OrderItemJpaRepository orderItemRepository;
    private final OrderBatchDraftJpaRepository draftRepository;
    private final OrderBatchImportJpaRepository importRepository;
    private final OrderBatchJpaMapper jpaMapper;

    public BlockingOrderBatchImportRepositoryAdapter(
            OrderJpaRepository orderRepository,
            OrderItemJpaRepository orderItemRepository,
            OrderBatchDraftJpaRepository draftRepository,
            OrderBatchImportJpaRepository importRepository,
            OrderBatchJpaMapper jpaMapper) {
        this.orderRepository = orderRepository;
        this.orderItemRepository = orderItemRepository;
        this.draftRepository = draftRepository;
        this.importRepository = importRepository;
        this.jpaMapper = jpaMapper;
    }

    @Override
    public void saveAll(Long batchId, Iterable<? extends OrderBatchDraft> drafts) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        List<OrderBatchDraftJpaEntity> rows = new ArrayList<>();
        for (OrderBatchDraft draft : drafts) {
            rows.add(jpaMapper.toNewDraftEntity(batchId, now, draft));
        }
        if (rows.isEmpty()) return;
        draftRepository.saveAll(rows);
    }

    @Override
    public void writeUploadResult(Long batchId, boolean succeeded) {
        importRepository.writeResult(batchId, OrderBatchImportStatus.UPLOAD_IN_PROGRESS.name(),
                succeeded, OrderBatchDraftStatus.PENDING.name(),
                OrderBatchImportStatus.PENDING.name(), OrderBatchImportStatus.UPLOAD_FAILED.name());
    }

    @Override
    public List<OrderBatchDraft> findApprovalPage(Long batchId, long afterId, int size) {
        return draftRepository
                .findByBatchIdAndIdGreaterThanOrderByIdAsc(batchId, afterId, PageRequest.of(0, size))
                .stream()
                .map(jpaMapper::toDomain)
                .toList();
    }

    @Override
    @FlowStep(
            flow = "place_order",
            id = "order.approve_batch_chunk",
            next = @FlowNext(step = "order.await_execute", via = FlowTransport.LOCAL, when = "Approved drafts"))
    public void approveChunk(Long batchId, List<OrderBatchDraft> drafts) {
        if (drafts.isEmpty()) return;

        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        OffsetDateTime nowTz = OffsetDateTime.now(ZoneOffset.UTC);
        List<ApprovedOrder> orders = new ArrayList<>(drafts.size());
        List<OrderItemJpaEntity> items = new ArrayList<>(drafts.size());
        for (OrderBatchDraft draft : drafts) {
            if (draft.status() == OrderBatchDraftStatus.APPROVED) continue;
            OrderJpaEntity order = jpaMapper.toPendedOrder(batchId, draft, now);
            // Sequence generator assigns the id during persist, so items can reference it.
            orderRepository.save(order);
            orders.add(new ApprovedOrder(draft, order.id, order.totalAmount));
            items.add(jpaMapper.toOrderItem(order.id, draft));
        }
        if (orders.isEmpty()) return;

        orderItemRepository.saveAll(items);
        markDraftsApproved(batchId, orders, nowTz);
    }

    @Override
    public void writeApproveResult(Long batchId, boolean succeeded) {
        importRepository.writeResult(batchId, OrderBatchImportStatus.APPROVE_IN_PROGRESS.name(),
                succeeded, OrderBatchDraftStatus.APPROVED.name(),
                OrderBatchImportStatus.APPROVE_SUCCEEDED.name(), OrderBatchImportStatus.APPROVE_FAILED.name());
    }

    private void markDraftsApproved(Long batchId, List<ApprovedOrder> orders, OffsetDateTime now) {
        Map<Long, ApprovedOrder> byDraftId = new HashMap<>(orders.size() * 2);
        for (ApprovedOrder order : orders) {
            byDraftId.put(order.draft().id(), order);
        }
        for (OrderBatchDraftJpaEntity row : draftRepository.findAllById(byDraftId.keySet())) {
            ApprovedOrder order = byDraftId.get(row.id);
            if (order == null) continue;
            row.status = OrderBatchDraftStatus.APPROVED.name();
            row.orderId = order.orderId();
            row.error = null;
            row.updatedAt = now;
        }
        // Rows are managed inside the chunk transaction; dirty checking flushes the update.
    }

    private record ApprovedOrder(
            OrderBatchDraft draft,
            Long orderId,
            long totalAmount) {
    }
}
