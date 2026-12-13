package com.miniecommerce.order.adapter.inbound.rest;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.common.storage.UploadTempFileStagerReactor;
import com.miniecommerce.order.app.command.ApproveOrderBatchImportCommand;
import com.miniecommerce.order.app.command.ImportOrderBatchCommand;
import com.miniecommerce.order.app.command.ListOrderBatchImportsCommand;
import com.miniecommerce.order.app.port.inbound.OrderBatchImportUseCase;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchExecuteResult;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportDetail;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportPage;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.multipart.FilePart;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/orders/imports")
public class OrderBatchImportController {
    private final OrderBatchImportUseCase orderBatchImportUseCase;
    private final UploadTempFileStagerReactor stager;

    public OrderBatchImportController(OrderBatchImportUseCase orderBatchImportUseCase,
                                      UploadTempFileStagerReactor stager) {
        this.orderBatchImportUseCase = orderBatchImportUseCase;
        this.stager = stager;
    }

    @GetMapping
    public Mono<ApiResponse<OrderBatchImportPage>> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return orderBatchImportUseCase.list(new ListOrderBatchImportsCommand(page, size))
                .map(result -> ApiResponse.success(result, "Order batch imports retrieved"));
    }

    @GetMapping("/{importId}")
    public Mono<ApiResponse<OrderBatchImportDetail>> getDetail(
            @PathVariable Long importId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        return orderBatchImportUseCase.getDetail(importId, page, size)
                .map(detail -> ApiResponse.success(detail, "Order batch import details retrieved"));
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<ApiResponse<Long>> upload(@RequestPart("file") FilePart file) {
        return stager.stage(file, "orders-", ".csv",
                        f -> ImportOrderBatchCommand.create(f.filename(), f.size(), f.path()))
                .flatMap(orderBatchImportUseCase::importFile)
                .map(id -> ApiResponse.success(id, "Order batch import submitted"));
    }

    @PostMapping("/{importId}/approve")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<ApiResponse<Long>> approve(@PathVariable Long importId) {
        return orderBatchImportUseCase.approve(new ApproveOrderBatchImportCommand(importId))
                .map(id -> ApiResponse.success(id, "Order batch approval submitted"));
    }

    @PostMapping("/{importId}/execute")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<ApiResponse<OrderBatchExecuteResult>> execute(@PathVariable Long importId) {
        return orderBatchImportUseCase.execute(importId)
                .map(result -> ApiResponse.success(result, "Order batch execution submitted"));
    }
}
