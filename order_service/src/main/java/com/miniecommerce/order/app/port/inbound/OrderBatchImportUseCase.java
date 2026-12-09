package com.miniecommerce.order.app.port.inbound;

import com.miniecommerce.order.app.command.ApproveOrderBatchImportCommand;
import com.miniecommerce.order.app.command.ImportOrderBatchCommand;
import com.miniecommerce.order.app.command.ListOrderBatchImportsCommand;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchExecuteResult;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportDetail;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportPage;
import reactor.core.publisher.Mono;

public interface OrderBatchImportUseCase {
    Mono<OrderBatchImportPage> list(ListOrderBatchImportsCommand command);

    Mono<OrderBatchImportDetail> getDetail(Long importId, int page, int size);

    Mono<Long> importFile(ImportOrderBatchCommand command);

    Mono<Long> approve(ApproveOrderBatchImportCommand command);

    /**
     * Re-runs the post-commit place_order step for every PENDING order belonging to the import.
     * Returns as soon as the work is accepted; the orders are processed in the background.
     */
    Mono<OrderBatchExecuteResult> execute(Long importId);
}
