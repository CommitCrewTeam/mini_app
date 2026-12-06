package com.miniecommerce.order.app.port.inbound;

import com.miniecommerce.order.app.command.ApproveOrderBatchImportCommand;
import com.miniecommerce.order.app.command.ImportOrderBatchCommand;
import com.miniecommerce.order.app.command.ListOrderBatchImportsCommand;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportDetail;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportPage;
import reactor.core.publisher.Mono;

public interface OrderBatchImportUseCase {
    Mono<OrderBatchImportPage> list(ListOrderBatchImportsCommand command);

    Mono<OrderBatchImportDetail> getDetail(Long importId, int page, int size);

    Mono<Long> importFile(ImportOrderBatchCommand command);

    Mono<Long> approve(ApproveOrderBatchImportCommand command);
}
