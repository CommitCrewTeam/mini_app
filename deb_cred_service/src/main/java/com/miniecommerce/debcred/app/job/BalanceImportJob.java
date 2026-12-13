package com.miniecommerce.debcred.app.job;

import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.batch.SpringBatchSupport.BatchFileLifecycle;
import com.miniecommerce.common.batch.SpringBatchSupport;
import com.miniecommerce.common.batch.SpringBatchSupport.EdgeCaseHandler;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateSourceRow;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.batch.item.ItemReader;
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
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.DefaultTransactionAttribute;

/** The whole balance-update pipeline: upload, validate and the result callback at the end. */
@Component
public class BalanceImportJob {
    public static final String IMPORT_STEP = "importBalanceEntriesStep";
    public static final String IMPORT_JOB = "balanceImport";
    public static final String VALIDATION_JOB = "balanceImportValidation";
    public static final String VALIDATION_STEP = "validateBalanceImportStep";

    private final BatchJobSubmitter submitter;
    private final Job importPipeline;
    private final Job validationPipeline;
    private final BalanceUpdateImportRepositoryPort imports;
    private final BalanceUpdateEntryRepositoryPort entries;
    private final BatchFileLifecycle fileLifecycle;
    private final DelimitedLineTokenizer csvTokenizer = new DelimitedLineTokenizer();

    public BalanceImportJob(@Qualifier("balanceImportSubmitter") BatchJobSubmitter submitter,
            @Lazy @Qualifier(IMPORT_JOB) Job importPipeline,
            @Lazy @Qualifier(VALIDATION_JOB) Job validationPipeline,
            BalanceUpdateImportRepositoryPort imports,
            BalanceUpdateEntryRepositoryPort entries, FileUtil files) {
        this.submitter = submitter;
        this.importPipeline = importPipeline;
        this.validationPipeline = validationPipeline;
        this.imports = imports;
        this.entries = entries;
        this.fileLifecycle = new BatchFileLifecycle(files);
        csvTokenizer.setNames("account_id", "direction", "amount", "currency");
    }

    /** Submission transfers ownership of the staged file to the background job. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public JobExecution submitImport(Long importId, Path inputFile) {
        return submitter.submitJob(importPipeline, new JobParametersBuilder()
                .addLong("importId", importId)
                .addString("inputFile", inputFile.toAbsolutePath().toString())
                .toJobParameters(),
                fileLifecycle.onSubmissionFailed(inputFile,
                        () -> failUpload(importId, "Cannot start import job")));
    }

    /** Re-runs validation for an import that already has uploaded entries. */
    public JobExecution submitValidation(Long importId) {
        return submitter.submitJob(validationPipeline, new JobParametersBuilder()
                .addLong("importId", importId)
                .addString("attempt", UUID.randomUUID().toString())
                .toJobParameters(),
                () -> failValidation(importId, "Cannot start validation job"));
    }

    // --- pipeline-end side effects -------------------------------------------------------

    void finish(JobExecution execution) {
        fileLifecycle.afterJob(execution, () -> {
            var params = execution.getJobParameters();
            var importId = params.getLong("importId");
            var completed = SpringBatchSupport.isJobCompleted(execution);
            var uploadStepCompleted = SpringBatchSupport.isStepCompleted(execution, IMPORT_STEP);
            var error = SpringBatchSupport.getFailureMessage(execution);
            updateImport(importId, header -> {
                boolean validationPhase = uploadStepCompleted
                        || header.getStatus() == BalanceUpdateImportStatus.VALIDATE_IN_PROGRESS;
                applyCounts(header, importId);
                if (!completed) {
                    if (validationPhase) header.markValidationFailed(error);
                    else header.markUploadFailed(error);
                } else if (entries.countPendingValidationEntries(importId) > 0) {
                    header.markValidationFailed("Some rows remain pending; validation is incomplete");
                }
            });
        });
    }

    void failUpload(Long importId, String error) {
        updateImport(importId, header -> header.markUploadFailed(error));
    }

    private void updateImport(Long importId, Consumer<BalanceUpdateImport> update) {
        imports.findById(importId).ifPresent(header -> {
            update.accept(header);
            imports.save(header);
        });
    }

    void failValidation(Long importId, String error) {
        imports.findById(importId).ifPresent(header -> {
            header.markValidationFailed(error);
            imports.save(header);
        });
    }

    private void applyCounts(BalanceUpdateImport header, Long importId) {
        var summary = entries.summarizeStatuses(importId);
        header.applyUploadResult(summary.totalEntries(), summary.validEntries(),
                summary.warningEntries(), summary.invalidEntries(), null);
    }

    // --- upload step --------------------------------------------------------------------

    @Bean
    @StepScope
    public FlatFileItemReader<BalanceUpdateSourceRow> balanceCsvReader(
            @Value("#{jobParameters['inputFile']}") String inputFile) {
        return new FlatFileItemReaderBuilder<BalanceUpdateSourceRow>()
                .name("balanceCsvReader")
                .resource(new FileSystemResource(inputFile))
                .linesToSkip(1)
                .encoding(StandardCharsets.UTF_8.name())
                .comments(new String[0])
                .saveState(false)
                .lineMapper(this::mapCsvLine)
                .build();
    }

    private BalanceUpdateSourceRow mapCsvLine(String line, int lineNumber) {
        // A null item ends the reader, so blank lines stay items and the processor rejects them.
        if (line.isBlank()) {
            return new BalanceUpdateSourceRow(lineNumber, null, null, null, null, null, true);
        }
        try {
            var fields = csvTokenizer.tokenize(line.trim());
            return new BalanceUpdateSourceRow(lineNumber, fields.readString("account_id"),
                    fields.readString("direction"), fields.readString("amount"),
                    fields.readString("currency"), null, false);
        } catch (RuntimeException error) {
            // Keep the row so the domain factory persists it as INVALID with the parse error.
            return new BalanceUpdateSourceRow(lineNumber, null, null, null, null,
                    "Cannot parse CSV columns", false);
        }
    }

    @Bean
    @StepScope
    public ItemProcessor<BalanceUpdateSourceRow, BalanceUpdateEntry> balanceImportEntryProcessor() {
        return row -> {
            var entry = row.blankLine() ? null : BalanceUpdateEntry.fromRow(row.rowNumber(), row);
            if (entry == null) {
                var message = "The uploaded file contains a blank line; fix the CSV and upload again";
                throw new AppException(ErrorCode.BAD_REQUEST, message);
            }
            return entry;
        };
    }

    @Bean
    @StepScope
    public ItemWriter<BalanceUpdateEntry> balanceImportWriter(
            @Value("#{jobParameters['importId']}") Long importId, BalanceUpdateEntryRepositoryPort entries) {
        return chunk -> entries.saveImportedEntries(importId, chunk.getItems());
    }

    @Bean(IMPORT_STEP)
    public Step importBalanceEntriesStep(JobRepository repository, PlatformTransactionManager transactions,
            @Qualifier("balanceCsvReader") FlatFileItemReader<BalanceUpdateSourceRow> reader,
            @Qualifier("balanceImportEntryProcessor") ItemProcessor<BalanceUpdateSourceRow, BalanceUpdateEntry> processor,
            @Qualifier("balanceImportWriter") ItemWriter<BalanceUpdateEntry> writer,
            @Value("${app.import.batch-size:200}") int size) {
        return new StepBuilder(IMPORT_STEP, repository)
                .<BalanceUpdateSourceRow, BalanceUpdateEntry>chunk(
                        SpringBatchSupport.requireBatchSize(size, 200), transactions)
                .transactionAttribute(new DefaultTransactionAttribute(TransactionDefinition.PROPAGATION_NOT_SUPPORTED))
                .reader(reader).processor(processor).writer(writer)
                .listener(EdgeCaseHandler.failStepWhenNoData("The uploaded file has no data rows"))
                .build();
    }

    @Bean(IMPORT_JOB)
    public Job balanceImport(JobRepository repository,
            @Qualifier(IMPORT_STEP) Step importEntriesStep,
            @Qualifier(VALIDATION_STEP) Step validateEntriesStep) {
        return new JobBuilder(IMPORT_JOB, repository).preventRestart()
                .listener(SpringBatchSupport.afterJobFactory(this::finish))
                .start(importEntriesStep).next(validateEntriesStep).build();
    }

    // --- validate step ------------------------------------------------------------------

    @Bean
    @StepScope
    public ItemReader<BalanceUpdateEntry> balanceValidationReader(
            @Value("#{jobParameters['importId']}") Long importId,
            @Value("${app.import.batch-size:200}") int size, BalanceUpdateEntryRepositoryPort entries) {
        return new ValidationReader(entries, importId, SpringBatchSupport.requireBatchSize(size, 200));
    }

    @Bean
    @StepScope
    public ItemWriter<BalanceUpdateEntry> balanceValidationWriter(
            @Value("#{jobParameters['importId']}") Long importId,
            AccountBalanceQueryPort accounts, BalanceUpdateEntryRepositoryPort entries) {
        return new ValidationWriter(importId, accounts, entries);
    }

    @Bean(VALIDATION_STEP)
    public Step validateBalanceImportStep(JobRepository repository, PlatformTransactionManager transactions,
            @Qualifier("balanceValidationReader") ItemReader<BalanceUpdateEntry> reader,
            @Qualifier("balanceValidationWriter") ItemWriter<BalanceUpdateEntry> writer,
            BalanceUpdateEntryRepositoryPort entries, @Value("${app.import.batch-size:200}") int size) {
        return new StepBuilder(VALIDATION_STEP, repository)
                .<BalanceUpdateEntry, BalanceUpdateEntry>chunk(
                        SpringBatchSupport.requireBatchSize(size, 200), transactions)
                .transactionAttribute(new DefaultTransactionAttribute(TransactionDefinition.PROPAGATION_NOT_SUPPORTED))
                .reader(reader).writer(writer)
                .build();
    }

    @Bean(VALIDATION_JOB)
    public Job balanceImportValidation(JobRepository repository,
            @Qualifier(VALIDATION_STEP) Step validate) {
        return new JobBuilder(VALIDATION_JOB, repository).preventRestart()
                .listener(SpringBatchSupport.afterJobFactory(this::finish))
                .start(validate).build();
    }

    private static final class ValidationReader implements ItemReader<BalanceUpdateEntry> {
        private final BalanceUpdateEntryRepositoryPort entries;
        private final Long importId;
        private final int size;
        private boolean lastBatch;
        private Iterator<BalanceUpdateEntry> buffer = List.<BalanceUpdateEntry>of().iterator();

        ValidationReader(BalanceUpdateEntryRepositoryPort entries, Long importId, int size) {
            this.entries = entries;
            this.importId = importId;
            this.size = size;
        }

        @Override
        public BalanceUpdateEntry read() {
            if (!buffer.hasNext()) {
                if (lastBatch) return null;
                var rows = entries.findPendingValidationEntries(importId, size);
                buffer = rows.iterator();
                lastBatch = rows.size() < size;
            }
            if (!buffer.hasNext()) return null;
            return buffer.next();
        }
    }

    private static final class ValidationWriter implements ItemWriter<BalanceUpdateEntry> {
        private final Long importId;
        private final AccountBalanceQueryPort accounts;
        private final BalanceUpdateEntryRepositoryPort entries;

        ValidationWriter(Long importId, AccountBalanceQueryPort accounts,
                BalanceUpdateEntryRepositoryPort entries) {
            this.importId = importId;
            this.accounts = accounts;
            this.entries = entries;
        }

        @Override
        public void write(Chunk<? extends BalanceUpdateEntry> chunk) {
            var rows = chunk.getItems();
            if (rows.isEmpty()) return;
            // Full-file fake_key validation: every batch checks its keys against all persisted
            // entries of this import, so duplicates split across batches are still found.
            var fakeKeys = rows.stream().map(BalanceUpdateEntry::getFakeKey)
                    .filter(Objects::nonNull).distinct().toList();
            Set<String> duplicateKeys = entries.findDuplicateFakeKeys(importId, fakeKeys);
            Map<Long, AccountBalanceSnapshot> snapshots = accounts.findByAccountIds(
                    rows.stream().map(BalanceUpdateEntry::getAccountId)
                            .filter(Objects::nonNull).distinct().toList());
            for (BalanceUpdateEntry entry : rows) {
                entry.validateForImport(duplicateKeys.contains(entry.getFakeKey()),
                        entry.getAccountId() == null ? null : snapshots.get(entry.getAccountId()));
            }
            entries.saveImportValidationResults(rows);
        }
    }
}
