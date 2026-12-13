package com.miniecommerce.debcred.app.job;

import com.miniecommerce.common.batch.SpringBatchSupport.JobLifeCycle;
import com.miniecommerce.common.batch.SpringBatchSupport.StepLifeCycle;
import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.batch.SpringBatchSupport.BatchFileLifecycle;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.common.transaction.TransactionRunner;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateSourceRow;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import jakarta.persistence.EntityManager;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.hibernate.Session;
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
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Component;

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
    private final TransactionRunner transactions;
    private final BatchFileLifecycle fileLifecycle;
    private final DelimitedLineTokenizer csvTokenizer = new DelimitedLineTokenizer();
    /** Spring Batch must not own a database transaction; boundaries live in TransactionRunner. */
    private final ResourcelessTransactionManager stepTransactions = new ResourcelessTransactionManager();

    public BalanceImportJob(@Qualifier("balanceImportSubmitter") BatchJobSubmitter submitter,
            @Lazy @Qualifier(IMPORT_JOB) Job importPipeline,
            @Lazy @Qualifier(VALIDATION_JOB) Job validationPipeline,
            BalanceUpdateImportRepositoryPort imports,
            BalanceUpdateEntryRepositoryPort entries, TransactionRunner transactions, FileUtil files) {
        this.submitter = submitter;
        this.importPipeline = importPipeline;
        this.validationPipeline = validationPipeline;
        this.imports = imports;
        this.entries = entries;
        this.transactions = transactions;
        this.fileLifecycle = new BatchFileLifecycle(files);
        csvTokenizer.setNames("account_id", "direction", "amount", "currency");
    }

    /** Submission transfers ownership of the staged file to the background job. */
    public JobExecution submitImport(Long importId, Path inputFile) {
        return submitter.submitJob(importPipeline, new JobParametersBuilder()
                .addLong("importId", importId)
                .addString("inputFile", inputFile.toAbsolutePath().toString())
                .toJobParameters(),
                fileLifecycle.createSubmissionFailureHandler(inputFile,
                        () -> transactions.required("debcred:import:mark-upload-failed",
                                () -> imports.findById(importId).ifPresent(header -> {
                                    header.markUploadFailed("Cannot start import job");
                                    imports.save(header);
                                }))));
    }

    /** Claims the import and re-runs validation for rows that are still pending. */
    public JobExecution submitValidation(Long importId) {
        if (!transactions.requiresNew("debcred:import:claim-validation",
                () -> imports.claimForValidation(importId))) {
            throw new AppException(ErrorCode.CONFLICT, "Import cannot be validated");
        }
        return submitter.submitJob(validationPipeline, new JobParametersBuilder()
                .addLong("importId", importId)
                .addString("attempt", UUID.randomUUID().toString())
                .toJobParameters(),
                () -> transactions.required("debcred:import:mark-validation-failed",
                        () -> imports.findById(importId).ifPresent(header -> {
                            header.markValidationFailed("Cannot start validation job");
                            imports.save(header);
                        })));
    }

    // --- pipeline-end side effects -------------------------------------------------------

    void finish(JobExecution execution) {
        fileLifecycle.saveJobResultAndDeleteInputFile(execution,
                () -> transactions.required("debcred:import:finish", () -> {
            var params = execution.getJobParameters();
            var importId = params.getLong("importId");
            var completed = JobLifeCycle.isJobCompleted(execution);
            var uploadStepCompleted = StepLifeCycle.isStepCompleted(execution, IMPORT_STEP);
            var error = JobLifeCycle.getJobFailureMessage(execution);
            imports.findById(importId).ifPresent(header -> {
                boolean validationPhase = uploadStepCompleted
                        || header.getStatus() == BalanceUpdateImportStatus.VALIDATE_IN_PROGRESS;
                var summary = entries.summarizeStatuses(importId);
                header.applyUploadResult(summary.totalEntries(), summary.validEntries(),
                        summary.warningEntries(), summary.invalidEntries(), null);
                if (!completed) {
                    if (validationPhase) header.markValidationFailed(error);
                    else header.markUploadFailed(error);
                } else if (entries.countPendingValidationEntries(importId) > 0) {
                    header.markValidationFailed("Some rows remain pending; validation is incomplete");
                }
                imports.save(header);
            });
        }));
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
                .lineMapper((line, lineNumber) -> {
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
                })
                .build();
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
        return chunk -> transactions.required("debcred:import:save-entries",
                () -> entries.saveImportedEntries(importId, chunk.getItems()));
    }

    @Bean(IMPORT_STEP)
    public Step importBalanceEntriesStep(JobRepository repository,
            @Qualifier("balanceCsvReader") FlatFileItemReader<BalanceUpdateSourceRow> reader,
            @Qualifier("balanceImportEntryProcessor") ItemProcessor<BalanceUpdateSourceRow, BalanceUpdateEntry> processor,
            @Qualifier("balanceImportWriter") ItemWriter<BalanceUpdateEntry> writer,
            @Value("${app.import.batch-size:10}") int size) {
        return new StepBuilder(IMPORT_STEP, repository)
                .<BalanceUpdateSourceRow, BalanceUpdateEntry>chunk(size, stepTransactions)
                .reader(reader).processor(processor).writer(writer)
                .build();
    }

    @Bean(IMPORT_JOB)
    public Job balanceImport(JobRepository repository,
            @Qualifier(IMPORT_STEP) Step importEntriesStep,
            @Qualifier(VALIDATION_STEP) Step validateEntriesStep) {
        return new JobBuilder(IMPORT_JOB, repository).preventRestart()
                .listener(JobLifeCycle.afterJobFactory(this::finish))
                .start(importEntriesStep).next(validateEntriesStep).build();
    }

    // --- validate step ------------------------------------------------------------------

    @Bean
    @StepScope
    public ItemReader<BalanceUpdateEntry> balanceValidationReader(
            @Value("#{jobParameters['importId']}") Long importId,
            @Value("${app.import.batch-size:10}") int size, BalanceUpdateEntryRepositoryPort entries) {
        return new ValidationReader(entries, importId, size);
    }

    @Bean
    @StepScope
    public ItemWriter<BalanceUpdateEntry> balanceValidationWriter(
            @Value("#{jobParameters['importId']}") Long importId,
            AccountBalanceQueryPort accounts, BalanceUpdateEntryRepositoryPort entries,
            EntityManager entityManager,
            @Value("${app.import.profile.tx-hold-seconds:10}") int txHoldSeconds) {
        return new ValidationWriter(importId, accounts, entries, transactions,
                entityManager, txHoldSeconds);
    }

    @Bean(VALIDATION_STEP)
    public Step validateBalanceImportStep(JobRepository repository,
            @Qualifier("balanceValidationReader") ItemReader<BalanceUpdateEntry> reader,
            @Qualifier("balanceValidationWriter") ItemWriter<BalanceUpdateEntry> writer,
            BalanceUpdateEntryRepositoryPort entries, @Value("${app.import.batch-size:10}") int size) {
        return new StepBuilder(VALIDATION_STEP, repository)
                .<BalanceUpdateEntry, BalanceUpdateEntry>chunk(size, stepTransactions)
                .reader(reader).writer(writer)
                .build();
    }

    @Bean(VALIDATION_JOB)
    public Job balanceImportValidation(JobRepository repository,
            @Qualifier(VALIDATION_STEP) Step validate) {
        return new JobBuilder(VALIDATION_JOB, repository).preventRestart()
                .listener(JobLifeCycle.afterJobFactory(this::finish))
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
        private final TransactionRunner transactions;
        private final EntityManager entityManager;
        private final int txHoldSeconds;

        ValidationWriter(Long importId, AccountBalanceQueryPort accounts,
                BalanceUpdateEntryRepositoryPort entries, TransactionRunner transactions,
                EntityManager entityManager, int txHoldSeconds) {
            this.importId = importId;
            this.accounts = accounts;
            this.entries = entries;
            this.transactions = transactions;
            this.entityManager = entityManager;
            this.txHoldSeconds = txHoldSeconds;
        }

        @Override
        public void write(Chunk<? extends BalanceUpdateEntry> chunk) {
            var rows = chunk.getItems();
            if (rows.isEmpty()) return;
            // Remote/HTTP work runs before any transaction is opened.
            Map<Long, AccountBalanceSnapshot> snapshots = accounts.findByAccountIds(
                    rows.stream().map(BalanceUpdateEntry::getAccountId)
                            .filter(Objects::nonNull).distinct().toList());
            // Full-file fake_key validation: every batch checks its keys against all persisted
            // entries of this import, so duplicates split across batches are still found.
            transactions.required("debcred:import:save-validation-results", () -> {
                var fakeKeys = rows.stream().map(BalanceUpdateEntry::getFakeKey)
                        .filter(Objects::nonNull).distinct().toList();
                Set<String> duplicateKeys = entries.findDuplicateFakeKeys(importId, fakeKeys);
                for (BalanceUpdateEntry entry : rows) {
                    entry.validateForImport(duplicateKeys.contains(entry.getFakeKey()),
                            entry.getAccountId() == null ? null : snapshots.get(entry.getAccountId()));
                }
                entries.saveImportValidationResults(rows);
                holdTransactionOpenForProfiling();

                System.out.println("__________DONE");
            });
        }

        /**
         * Profiling-only hook (disabled by default). Keeps the JPA transaction open and visible in
         * {@code pg_stat_activity} after the writes, so row locks and transaction age can be inspected.
         * {@code SET LOCAL application_name} names the transaction in Postgres; {@code pg_sleep} keeps
         * it in the {@code active} state instead of {@code idle in transaction}.
         */
        private void holdTransactionOpenForProfiling() {
            if (txHoldSeconds <= 0) {
                return;
            }
            entityManager.unwrap(Session.class).doWork(connection -> {
                try (var statement = connection.createStatement()) {
                    statement.execute(
                            "SET LOCAL application_name = 'debcred:balance-import:validate'");
                    statement.execute("SELECT pg_sleep(" + txHoldSeconds + ")");
                }
            });
        }
    }
}
