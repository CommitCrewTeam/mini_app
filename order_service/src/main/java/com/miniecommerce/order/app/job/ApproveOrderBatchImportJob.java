package com.miniecommerce.order.app.job;

import com.miniecommerce.common.batch.SpringBatchSupport.StepLifeCycle;

import com.miniecommerce.common.batch.SpringBatchSupport.JobLifeCycle;
import com.miniecommerce.common.batch.BatchJobSubmitter;

import com.miniecommerce.order.app.port.outbound.persistence.BlockingOrderBatchImportRepositoryPort;
import com.miniecommerce.order.domain.OrderBatchDraft;
import com.miniecommerce.order.domain.enums.OrderBatchDraftStatus;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.UUID;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.support.SynchronizedItemReader;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Approves an order batch by turning every draft row into a PENDING order and its item.
 * Approval does not start stock reservation or payment; the batch execute endpoint does that.
 */
@Component
public class ApproveOrderBatchImportJob {
    private static final String IMPORT_ID = "importId";
    private static final int APPROVAL_CHUNK_SIZE = 500;

    private final BatchJobSubmitter submitter;
    private final Job approvalJob;
    private final BlockingOrderBatchImportRepositoryPort blockingRepository;

    public ApproveOrderBatchImportJob(
            @Qualifier("batchImportSubmitter") BatchJobSubmitter submitter,
            @Lazy @Qualifier(OrderBatchImportUtils.APPROVE_JOB) Job approvalJob,
            BlockingOrderBatchImportRepositoryPort blockingRepository) {
        this.submitter = submitter;
        this.approvalJob = approvalJob;
        this.blockingRepository = blockingRepository;
    }

    public JobExecution submit(Long importId) {
        return submitter.submitJob(approvalJob, new JobParametersBuilder()
                        .addLong(IMPORT_ID, importId)
                        // Unique attempt lets a failed approval be submitted again with the same import.
                        .addString("attempt", UUID.randomUUID().toString())
                        .toJobParameters(),
                () -> blockingRepository.writeApproveResult(importId, false));
    }

    /**
     * Batch wiring kept separate from the approval operation in this file.
     */
    @Configuration(proxyBeanMethods = false)
    public static class ApprovalConfiguration {

        @Bean
        @StepScope
        public ItemReader<OrderBatchDraft> orderBatchApprovalReader(
                @Value("#{jobParameters['importId']}") Long importId,
                BlockingOrderBatchImportRepositoryPort blockingRepository) {
            return new SynchronizedItemReader<>(
                    new PagedRecordReader(blockingRepository, importId, APPROVAL_CHUNK_SIZE));
        }

        @Bean
        public ItemProcessor<OrderBatchDraft, OrderBatchDraft> orderBatchApprovalProcessor() {
            // Already approved records are filtered so re-approval only retries the rest.
            return record -> record.status() == OrderBatchDraftStatus.APPROVED ? null : record;
        }

        @Bean
        @StepScope
        public ItemWriter<OrderBatchDraft> orderBatchApprovalWriter(
                @Value("#{jobParameters['importId']}") Long importId,
                BlockingOrderBatchImportRepositoryPort blockingRepository) {
            return chunk -> blockingRepository.approveChunk(importId, new ArrayList<>(chunk.getItems()));
        }

        @Bean(OrderBatchImportUtils.APPROVE_STEP)
        public Step orderBatchApproveStep(
                JobRepository repository,
                PlatformTransactionManager transactionManager,
                @Qualifier("orderBatchApprovalReader") ItemReader<OrderBatchDraft> reader,
                @Qualifier("orderBatchApprovalProcessor") ItemProcessor<OrderBatchDraft, OrderBatchDraft> processor,
                @Qualifier("orderBatchApprovalWriter") ItemWriter<OrderBatchDraft> writer) {
            return new StepBuilder(OrderBatchImportUtils.APPROVE_STEP, repository)
                    .<OrderBatchDraft, OrderBatchDraft>chunk(APPROVAL_CHUNK_SIZE, transactionManager)
                    .reader(reader)
                    .processor(processor)
                    .writer(writer)
                    .build();
        }

        @Bean(OrderBatchImportUtils.APPROVE_JOB)
        public Job orderBatchApproveJob(
                JobRepository repository,
                @Qualifier(OrderBatchImportUtils.APPROVE_STEP) Step approveStep,
                BlockingOrderBatchImportRepositoryPort blockingRepository) {
            return new JobBuilder(OrderBatchImportUtils.APPROVE_JOB, repository)
                    .preventRestart()
                    .listener(JobLifeCycle.afterJobFactory(execution -> {
                        Long id = execution.getJobParameters().getLong(IMPORT_ID);
                        boolean approved = JobLifeCycle.isJobCompleted(execution)
                                && StepLifeCycle.isStepCompleted(
                                execution, OrderBatchImportUtils.APPROVE_STEP);
                        blockingRepository.writeApproveResult(id, approved);
                    }))
                    .start(approveStep)
                    .build();
        }
    }

    private static final class PagedRecordReader implements ItemReader<OrderBatchDraft> {
        private final BlockingOrderBatchImportRepositoryPort blockingRepository;
        private final Long importId;
        private final int pageSize;
        private long afterId;
        private boolean exhausted;
        private Iterator<OrderBatchDraft> page = List.<OrderBatchDraft>of().iterator();

        private PagedRecordReader(BlockingOrderBatchImportRepositoryPort blockingRepository,
                                  Long importId, int pageSize) {
            this.blockingRepository = blockingRepository;
            this.importId = importId;
            this.pageSize = pageSize;
        }

        @Override
        public OrderBatchDraft read() {
            if (exhausted) {
                return null;
            }
            if (!page.hasNext()) {
                // Keyset paging by id works even as the writer marks earlier rows APPROVED.
                List<OrderBatchDraft> rows =
                        blockingRepository.findApprovalPage(importId, afterId, pageSize);
                if (rows.isEmpty()) {
                    exhausted = true;
                    return null;
                }
                afterId = rows.get(rows.size() - 1).id();
                page = rows.iterator();
            }
            return page.next();
        }
    }
}
