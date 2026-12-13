package com.miniecommerce.order.app.job;

import com.miniecommerce.common.batch.SpringBatchSupport.StepLifeCycle;

import com.miniecommerce.common.batch.SpringBatchSupport.JobLifeCycle;
import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.batch.SpringBatchSupport.BatchFileLifecycle;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.order.app.port.outbound.persistence.BlockingOrderBatchImportRepositoryPort;
import com.miniecommerce.order.domain.OrderBatchDraft;
import com.miniecommerce.order.domain.enums.OrderBatchDraftStatus;
import java.nio.file.Path;
import java.util.List;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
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
import org.springframework.batch.item.file.transform.FieldSet;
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
 * <p>CSV header: {@code accountId,productId,quantity,unitPrice,shippingFee,saga_step_fail}. Each row is one
 * single-item order; the order id is generated when the batch is approved.
 */
@Component
public class SpringBatchOrderBatchImportJob {

    private final BatchJobSubmitter submitter;
    private final Job job;
    private final BlockingOrderBatchImportRepositoryPort blockingRepository;
    private final BatchFileLifecycle fileLifecycle;
    // Excel writes ';' or tab delimited files in some locales, so accept those too.
    private final List<DelimitedLineTokenizer> csvTokenizers = List.of(
            new DelimitedLineTokenizer(","),
            new DelimitedLineTokenizer(";"),
            new DelimitedLineTokenizer("\t"));

    public SpringBatchOrderBatchImportJob(
            @Qualifier("batchImportSubmitter") BatchJobSubmitter submitter,
            @Lazy @Qualifier(OrderBatchImportUtils.UPLOAD_JOB) Job job,
            BlockingOrderBatchImportRepositoryPort blockingRepository,
            FileUtil fileUtil) {
        this.submitter = submitter;
        this.job = job;
        this.blockingRepository = blockingRepository;
        this.fileLifecycle = new BatchFileLifecycle(fileUtil);
        // The optional sixth column is saga_step_fail; five-column files remain supported.
    }

    public JobExecution submit(Long importId, Path input) {
        return submitter.submitJob(job, new JobParametersBuilder()
                .addLong("importId", importId)
                .addString("inputFile", input.toAbsolutePath().toString())
                .toJobParameters(), fileLifecycle.createSubmissionFailureHandler(input,
                        () -> blockingRepository.writeUploadResult(importId, false)));
    }

    @Bean
    @StepScope
    public FlatFileItemReader<OrderBatchSourceRow> orderCsvReader(
            @Value("#{jobParameters['inputFile']}") String inputFile) {
        return new FlatFileItemReaderBuilder<OrderBatchSourceRow>()
                .name("orderCsvReader")
                .resource(new FileSystemResource(inputFile))
                .linesToSkip(1)
                .lineMapper((line, lineNumber) -> {
                    String cleaned = line == null ? "" : line.replace("\uFEFF", "").trim();
                    if (cleaned.isEmpty()) {
                        return new OrderBatchSourceRow(lineNumber, null, null, null, null, null, null, null);
                    }

                    FieldSet fields = null;
                    for (DelimitedLineTokenizer tokenizer : csvTokenizers) {
                        try {
                            FieldSet candidate = tokenizer.tokenize(cleaned);
                            if (candidate.getFieldCount() == 5 || candidate.getFieldCount() == 6) {
                                fields = candidate;
                                break;
                            }
                            if (fields == null || candidate.getFieldCount() > fields.getFieldCount()) {
                                fields = candidate;
                            }
                        } catch (Exception ignored) {
                            // Try the next delimiter; the real cause is reported below.
                        }
                    }

                    if (fields == null || (fields.getFieldCount() != 5 && fields.getFieldCount() != 6)) {
                        int found = fields == null ? 0 : fields.getFieldCount();
                        return new OrderBatchSourceRow(lineNumber, null, null, null, null, null, null,
                                "expected 5 or 6 columns but found " + found + " in \"" + (cleaned.length() <= 120 ? cleaned : cleaned.substring(0, 120) + "...") + "\"");
                    }

                    return new OrderBatchSourceRow(
                            lineNumber,
                            fields.readString(0),
                            fields.readString(1),
                            fields.readString(2),
                            fields.readString(3),
                            fields.readString(4),
                            fields.getFieldCount() == 6 ? fields.readString(5) : "",
                            null);
                })
                .build();
    }

    @Bean
    public ItemProcessor<OrderBatchSourceRow, OrderBatchDraft> orderBatchProcessor() {
        return row -> {
            if (row.errorMessage() != null) {
                throw new AppException(ErrorCode.BAD_REQUEST,
                        "Row " + row.rowNumber() + ": " + row.errorMessage());
            }
            if (row.isBlank()) {
                return null;
            }
            List<SagaStepFail> sagaStepFail;
            try {
                sagaStepFail = SagaStepFail.parse(row.sagaStepFail());
            } catch (IllegalArgumentException e) {
                throw new AppException(ErrorCode.BAD_REQUEST,
                        "Row " + row.rowNumber()
                                + ": saga_step_fail must be PAYMENT, SHIPPING or PAYMENT|SHIPPING");
            }
            try {
                Long accountId = parsePositiveLong(row.accountId(), "accountId");
                String productId = row.productId().trim();
                long phoneId = parsePositiveLong(productId, "productId");
                int quantity;
                try {
                    int parsed = Integer.parseInt(row.quantity().trim());
                    if (parsed <= 0) throw new NumberFormatException();
                    quantity = parsed;
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException(
                            "quantity" + " must be a positive integer but was \"" + row.quantity().trim() + "\"");
                }
                long unitPrice = parseNonNegativeLong(row.unitPrice(), "unitPrice");
                long shippingFee = parseNonNegativeLong(row.shippingFee(), "shippingFee");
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
                        null,
                        sagaStepFail);
            } catch (IllegalArgumentException e) {
                throw new AppException(ErrorCode.BAD_REQUEST,
                        "Row " + row.rowNumber() + ": " + e.getMessage());
            }
        };
    }

    private static long parsePositiveLong(String value, String column) {
        try {
            long parsed = Long.parseLong(value.trim());
            if (parsed <= 0) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    column + " must be a positive integer but was \"" + value.trim() + "\"");
        }
    }

    private static long parseNonNegativeLong(String value, String column) {
        try {
            long parsed = Long.parseLong(value.trim());
            if (parsed < 0) throw new NumberFormatException();
            return parsed;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(
                    column + " must be a non-negative integer but was \"" + value.trim() + "\"");
        }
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
                .listener(JobLifeCycle.afterJobFactory(execution -> {
                    fileLifecycle.saveJobResultAndDeleteInputFile(execution, () -> {
                        Long id = execution.getJobParameters().getLong("importId");
                        boolean uploadSucceeded = JobLifeCycle.isJobCompleted(execution)
                                && StepLifeCycle.isStepCompleted(
                                execution, OrderBatchImportUtils.UPLOAD_STEP);
                        blockingRepository.writeUploadResult(id, uploadSucceeded);
                    });
                }))
                .start(upload)
                .build();
    }
}
