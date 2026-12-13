package com.miniecommerce.order.app.port.outbound.persistence;

import com.miniecommerce.order.domain.OrderBatchDraft;

import java.util.List;

public interface BlockingOrderBatchImportRepositoryPort {
    void saveAll(Long batchId, Iterable<? extends OrderBatchDraft> drafts);

    /**
     * Upload job result: UPLOAD_IN_PROGRESS -> PENDING / UPLOAD_FAILED.
     */
    void writeUploadResult(Long batchId, boolean succeeded);

    /**
     * Keyset page over all drafts of a batch. Paging by id keeps offsets stable while the
     * approval writer flips earlier rows to APPROVED.
     */
    List<OrderBatchDraft> findApprovalPage(Long batchId, long afterId, int size);

    /**
     * Insert the chunk as PENDING orders + items + outbox messages, then mark each draft
     * APPROVED with the generated order id.
     */
    void approveChunk(Long batchId, List<OrderBatchDraft> drafts);

    /**
     * Approval job result: APPROVE_IN_PROGRESS -> APPROVE_SUCCEEDED / APPROVE_FAILED.
     */
    void writeApproveResult(Long batchId, boolean succeeded);
}
