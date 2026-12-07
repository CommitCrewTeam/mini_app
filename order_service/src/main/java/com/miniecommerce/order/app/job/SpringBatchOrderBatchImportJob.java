package com.miniecommerce.order.app.job;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.order.app.port.outbound.persistence.BlockingOrderBatchImportRepositoryPort;
import com.miniecommerce.order.domain.OrderBatchDraft;
import com.miniecommerce.order.domain.enums.OrderBatchDraftStatus;
import java.nio.file.Path;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.item.file.FlatFileItemReader;
import org.springframework.batch.item.file.builder.FlatFileItemReaderBuilder;
import org.springframework.batch.item.file.transform.DelimitedLineTokenizer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Reads an order-batch CSV and stages every row in order_batch_draft.
 *
 * <p>CSV header: {@code accountId,productId,quantity,unitPrice,shippingFee}. Each row is one
 * single-item order; the order id is generated when the batch is approved.
 */
@Component
public class SpringBatchOrderBatchImportJob {

    private final BatchJobSubmitter submitter;
    private final Job job;
    private final BlockingOrderBatchImportRepositoryPort blockingRepository;
    private final FileUtil fileUtil;
    private final DelimitedLineTokenizer csvTokenizer = new DelimitedLineTokenizer();

    public SpringBatchOrderBatchImportJob(
            @Qualifier("batchImportSubmitter") BatchJobSubmitter submitter,
            @Lazy @Qualifier(OrderBatchImportUtils.UPLOAD_JOB) Job job,
            BlockingOrderBatchImportRepositoryPort blockingRepository,
            FileUtil fileUtil) {
        this.submitter = submitter;
        this.job = job;
        this.blockingRepository = blockingRepository;
        this.fileUtil = fileUtil;
        this.csvTokenizer.setNames("accountId", "productId", "quantity", "unitPrice", "shippingFee");
    }

    public JobExecution submit(Long importId, Path input) {
        return submitter.submit(job, new JobParametersBuilder()
                .addLong("importId", importId)
                .addString("inputFile", input.toAbsolutePath().toString())
                .toJobParameters(), () -> {
            try {
                blockingRepository.writeUploadResult(importId, false);
            } finally {
                fileUtil.deleteQuietly(input);
            }
        });
    }

    private JobExecutionListener statusListener() {
        return new JobExecutionListener() {
            @Override
            public void afterJob(JobExecution execution) {
                Long id = execution.getJobParameters().getLong("importId");
                try {
                    boolean uploadSucceeded = OrderBatchImportUtils.stepCompleted(
                            execution, OrderBatchImportUtils.UPLOAD_STEP);
                    blockingRepository.writeUploadResult(id, uploadSucceeded);
                } finally {
                    fileUtil.deleteQuietly(execution.getJobParameters().getString("inputFile"));
                }
            }
        };
    }

    @Bean
    @StepScope
    public FlatFileItemReader<OrderBatchSourceRow> orderCsvReader(
            @Value("#{jobParameters['inputFile']}") String inputFile) {
        return new FlatFileItemReaderBuilder<OrderBatchSourceRow>()
                .name("orderCsvReader")
                .resource(new FileSystemResource(inputFile))
                .linesToSkip(1)
                .lineMapper(this::mapCsvLine)
                .build();
    }

    private OrderBatchSourceRow mapCsvLine(String line, int lineNumber) {
        try {
            var f = csvTokenizer.tokenize(line);
            return new OrderBatchSourceRow(
                    lineNumber,
                    f.readString("accountId"),
                    f.readString("productId"),
                    f.readString("quantity"),
                    f.readString("unitPrice"),
                    f.readString("shippingFee"),
                    null);
        } catch (Exception e) {
            return new OrderBatchSourceRow(lineNumber, null, null, null, null, null,
                    "Cannot parse CSV columns");
        }
    }

    @Bean
    public ItemProcessor<OrderBatchSourceRow, OrderBatchDraft> orderBatchProcessor() {
        return row -> {
            if (row.errorMessage() != null) {
                throw new AppException(ErrorCode.BAD_REQUEST,
                        "Row " + row.rowNumber() + ": " + row.errorMessage());
            }
            String accountIdText = row.accountId().trim();
            String productId = row.productId().trim();
            try {
                Long accountId = Long.valueOf(accountIdText);
                if (accountId <= 0) throw new NumberFormatException();
                long phoneId = Long.parseLong(productId);
                if (phoneId <= 0) throw new NumberFormatException();
                int quantity = Integer.parseInt(row.quantity().trim());
                long unitPrice = Long.parseLong(row.unitPrice().trim());
                long shippingFee = Long.parseLong(row.shippingFee().trim());
                if (quantity <= 0 || unitPrice < 0 || shippingFee < 0) {
                    throw new IllegalArgumentException();
                }
                return new OrderBatchDraft(
                        null,
                        null,
                        row.rowNumber(),
                        accountId,
                        productId,
                        quantity,
                        unitPrice,
                        shippingFee,
                        null,
                        OrderBatchDraftStatus.PENDING,
                        null,
                        null,
                        null);
            } catch (Exception e) {
                throw new AppException(ErrorCode.BAD_REQUEST, "Invalid row " + row.rowNumber());
            }
        };
    }

    @Bean
    @StepScope
    public ItemWriter<OrderBatchDraft> orderBatchWriter(
            @Value("#{jobParameters['importId']}") Long importId) {
        return chunk -> blockingRepository.saveAll(importId, new java.util.ArrayList<>(chunk.getItems()));
    }

    @Bean(OrderBatchImportUtils.UPLOAD_JOB)
    public Job orderBatchUploadJob(
            JobRepository repository,
            PlatformTransactionManager transactionManager,
            FlatFileItemReader<OrderBatchSourceRow> reader,
            ItemProcessor<OrderBatchSourceRow, OrderBatchDraft> processor,
            @Qualifier("orderBatchWriter") ItemWriter<OrderBatchDraft> writer) {
        Step upload = new StepBuilder(OrderBatchImportUtils.UPLOAD_STEP, repository)
                .<OrderBatchSourceRow, OrderBatchDraft>chunk(500, transactionManager)
                .reader(reader)
                .processor(processor)
                .writer(writer)
                .build();

        return new JobBuilder(OrderBatchImportUtils.UPLOAD_JOB, repository)
                .preventRestart()
                .listener(statusListener())
                .start(upload)
                .build();
    }
}
