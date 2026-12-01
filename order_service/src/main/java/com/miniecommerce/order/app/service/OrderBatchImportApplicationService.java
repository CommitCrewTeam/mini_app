package com.miniecommerce.order.app.service;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.order.app.command.ApproveOrderBatchImportCommand;
import com.miniecommerce.order.app.command.ImportOrderBatchCommand;
import com.miniecommerce.order.app.command.ListOrderBatchImportsCommand;
import com.miniecommerce.order.app.job.ApproveOrderBatchImportJob;
import com.miniecommerce.order.app.job.SpringBatchOrderBatchImportJob;
import com.miniecommerce.order.app.port.inbound.OrderBatchImportUseCase;
import com.miniecommerce.order.app.port.outbound.persistence.OrderBatchImportRepositoryPort;
import com.miniecommerce.order.domain.OrderBatchImport;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportDetail;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportListItem;
import com.miniecommerce.order.domain.OrderBatchPojo.OrderBatchImportPage;
import com.miniecommerce.order.utils.BlockingTasks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

@Service
public class OrderBatchImportApplicationService implements OrderBatchImportUseCase {
    private static final Logger log = LoggerFactory.getLogger(OrderBatchImportApplicationService.class);

    private final OrderBatchImportRepositoryPort batchRepository;
    private final SpringBatchOrderBatchImportJob importJob;
    private final ApproveOrderBatchImportJob approveJob;
    private final BlockingTasks blockingTasks;
    private final FileUtil fileUtil;

    public OrderBatchImportApplicationService(OrderBatchImportRepositoryPort batchRepository,
            SpringBatchOrderBatchImportJob importJob,
            ApproveOrderBatchImportJob approveJob,
            BlockingTasks blockingTasks,
            FileUtil fileUtil) {
        this.batchRepository = batchRepository;
        this.importJob = importJob;
        this.approveJob = approveJob;
        this.blockingTasks = blockingTasks;
        this.fileUtil = fileUtil;
    }

    @Override
    public Mono<OrderBatchImportPage> list(ListOrderBatchImportsCommand command) {
        return batchRepository.findPage(command.page(), command.size())
                .map(this::toListItem)
                .collectList()
                .zipWith(batchRepository.count())
                .map(tuple -> OrderBatchImportPage.of(
                        tuple.getT1(), command.page(), command.size(), tuple.getT2()));
    }

    @Override
    public Mono<OrderBatchImportDetail> getDetail(Long importId, int page, int size) {
        if (importId == null || importId <= 0 || page < 0 || size < 1 || size > 100) {
            return Mono.error(new AppException(ErrorCode.BAD_REQUEST,
                    "Require positive importId, page >= 0 and size between 1 and 100"));
        }
        return batchRepository.findById(importId)
                .switchIfEmpty(Mono.error(new AppException(ErrorCode.NOT_FOUND,
                        "Order batch import not found")))
                .flatMap(header -> batchRepository.findDraftsByBatchId(importId, page, size)
                        .collectList()
                        .zipWith(batchRepository.countDraftsByBatchId(importId))
                        .map(r -> new OrderBatchImportDetail(
                                header,
                                r.getT1(),
                                page,
                                size,
                                r.getT2(),
                                (r.getT2() + size - 1) / size)));
    }

    @Override
    public Mono<Long> importFile(ImportOrderBatchCommand command) {
        return batchRepository.save(OrderBatchImport.uploading(command.originalFilename()))
                .flatMap(saved -> Mono.just(saved.getId())
                        // Emit the ID and completion before handing off job submission.
                        .doAfterTerminate(() -> blockingTasks.runInBackground(
                                () -> importJob.submit(saved.getId(), command.file()),
                                error -> log.error("Cannot submit order batch import {}",
                                        saved.getId(), error))))
                .doOnError(error -> fileUtil.deleteQuietly(command.file()));
    }

    @Override
    public Mono<Long> approve(ApproveOrderBatchImportCommand command) {
        Long importId = command.importId();
        var transition = OrderBatchImport.approvalStartTransition();
        return batchRepository.writeStatusIfStatusIn(
                        importId, transition.allowedStatuses(), transition.nextStatus())
                .flatMap(changed -> {
                    if (!changed) {
                        return Mono.error(new AppException(ErrorCode.CONFLICT,
                                "Order batch import cannot be approved"));
                    }
                    return batchRepository.findById(importId)
                            .switchIfEmpty(Mono.error(new AppException(ErrorCode.NOT_FOUND,
                                    "Order batch import not found")))
                            .flatMap(batch -> Mono.just(importId)
                                    .doAfterTerminate(() -> blockingTasks.runInBackground(
                                            () -> approveJob.submit(importId),
                                            error -> log.error(
                                                    "Cannot submit order batch approval {}",
                                                    importId, error))));
                });
    }

    private OrderBatchImportListItem toListItem(OrderBatchImport item) {
        return new OrderBatchImportListItem(
                item.getId(),
                item.getName(),
                item.getStatus(),
                item.getError(),
                item.getCreatedAt(),
                item.getUpdatedAt());
    }
}
