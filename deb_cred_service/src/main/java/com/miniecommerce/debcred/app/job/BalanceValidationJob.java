package com.miniecommerce.debcred.app.job;

import static com.miniecommerce.debcred.app.job.BalanceJobConstants.VALIDATION_JOB;
import static com.miniecommerce.debcred.app.job.BalanceJobConstants.VALIDATION_STEP;

import com.miniecommerce.common.batch.SpringBatchSupport.JobLifeCycle;
import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.transaction.TransactionRunner;
import com.miniecommerce.common.transaction.profiling.TransactionProfilingSupport;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import jakarta.persistence.EntityManager;

import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.item.ItemWriter;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Component;

/**
 * Validation-only submission and the validation step shared with the import pipeline.
 */
@Component
public class BalanceValidationJob {
    private final BatchJobSubmitter validationSubmitter;
    /**
     * Created by {@link #buildValidationOnlyPipeline}.
     */
    private final Job validationPipeline;
    private final BalanceUpdateImportRepositoryPort balanceUpdateImportRepository;
    private final BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository;
    private final TransactionRunner transactionRunner;
    private final ResourcelessTransactionManager stepTransactions = new ResourcelessTransactionManager();

    public BalanceValidationJob(@Qualifier("balanceImportSubmitter") BatchJobSubmitter validationSubmitter,
                                @Lazy @Qualifier(VALIDATION_JOB) Job validationPipeline,
                                BalanceUpdateImportRepositoryPort balanceUpdateImportRepository,
                                BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository, TransactionRunner transactionRunner) {
        this.validationSubmitter = validationSubmitter;
        this.validationPipeline = validationPipeline;
        this.balanceUpdateImportRepository = balanceUpdateImportRepository;
        this.balanceUpdateEntryRepository = balanceUpdateEntryRepository;
        this.transactionRunner = transactionRunner;
    }

    /**
     * Claims the import and re-runs validation for rows that are still pending.
     */
    public JobExecution submitValidation(Long importId) {
        if (!balanceUpdateImportRepository.claimForValidation(importId)) {
            throw new AppException(ErrorCode.CONFLICT, "Import cannot be validated");
        }
        return validationSubmitter.submitJob(validationPipeline, new JobParametersBuilder()
                        .addLong("importId", importId)
                        .addString("attempt", UUID.randomUUID().toString())
                        .toJobParameters(),
                () -> balanceUpdateImportRepository.markValidationFailedIfInProgress(
                        importId, "Cannot start validation job"));
    }

    void finishValidationJob(Long importId) {
        balanceUpdateImportRepository.findById(importId).ifPresent(header -> {
            var summary = balanceUpdateEntryRepository.summarizeStatuses(importId);
            var status = BalanceUpdateImport.isValidationValid(summary.totalEntries(), summary.validEntries(),
                    summary.warningEntries(), summary.invalidEntries())
                    ? BalanceUpdateImportStatus.VALIDATE_SUCCEEDED : BalanceUpdateImportStatus.VALIDATE_FAILED;
            String error = null;
            if (summary.pendingEntries() > 0) {
                status = BalanceUpdateImportStatus.VALIDATE_FAILED;
                error = "Some rows remain pending; validation is incomplete";
            }
            if (!balanceUpdateImportRepository.finishValidationIfVersionMatches(
                    importId, header.getVersion(), status, error)) {
                throw new AppException(ErrorCode.CONFLICT, "Import changed before validation results could be saved");
            }
        });
    }

    /**
     * Pipeline: {@link #buildValidationEntriesStep}, then {@link #finishValidationJob}.
     */
    @Bean(VALIDATION_JOB)
    public Job buildValidationOnlyPipeline(JobRepository batchJobRepository,
                                           @Qualifier(VALIDATION_STEP) Step validationEntriesStep) {
        return new JobBuilder(VALIDATION_JOB, batchJobRepository).preventRestart()
                .listener(JobLifeCycle.afterJobFactory(
                        execution -> finishValidationJob(execution.getJobParameters().getLong("importId"))))
                .start(validationEntriesStep).build();
    }

    // --- validate step ------------------------------------------------------------------

    @Bean
    @StepScope
    public ItemReader<BalanceUpdateEntry> readPendingValidationEntries(
            @Value("#{jobParameters['importId']}") Long importId,
            @Value("${app.import.batch-size:10}") int size, BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository) {
        return new PendingValidationEntryReader(balanceUpdateEntryRepository, importId, size);
    }

    @Bean
    @StepScope
    public ItemWriter<BalanceUpdateEntry> validateAndSaveEntryChunk(
            @Value("#{jobParameters['importId']}") Long importId,
            AccountBalanceQueryPort accountBalanceQueryPort, BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository,
            EntityManager entityManager,
            @Value("${app.import.profile.tx-hold-seconds:10}") int txHoldSeconds) {
        return new ValidateAndSaveEntryWriter(importId, accountBalanceQueryPort, balanceUpdateEntryRepository, transactionRunner,
                entityManager, txHoldSeconds);
    }

    /**
     * Shared by import and retry: {@link #readPendingValidationEntries} feeds
     * {@link #validateAndSaveEntryChunk}.
     */
    @Bean(VALIDATION_STEP)
    public Step buildValidationEntriesStep(JobRepository batchJobRepository,
                                           @Qualifier("readPendingValidationEntries") ItemReader<BalanceUpdateEntry> pendingValidationReader,
                                           @Qualifier("validateAndSaveEntryChunk") ItemWriter<BalanceUpdateEntry> validationResultWriter,
                                           @Value("${app.import.batch-size:10}") int size) {
        return new StepBuilder(VALIDATION_STEP, batchJobRepository)
                .<BalanceUpdateEntry, BalanceUpdateEntry>chunk(size, stepTransactions)
                .reader(pendingValidationReader).writer(validationResultWriter)
                .build();
    }

    private static final class PendingValidationEntryReader implements ItemReader<BalanceUpdateEntry> {
        private final BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository;
        private final Long importId;
        private final int size;
        private boolean lastBatch;
        private Iterator<BalanceUpdateEntry> buffer = List.<BalanceUpdateEntry>of().iterator();

        PendingValidationEntryReader(BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository, Long importId, int size) {
            this.balanceUpdateEntryRepository = balanceUpdateEntryRepository;
            this.importId = importId;
            this.size = size;
        }

        @Override
        public BalanceUpdateEntry read() {
            if (!buffer.hasNext()) {
                if (lastBatch) return null;
                var rows = balanceUpdateEntryRepository.findPendingValidationEntries(importId, size);
                buffer = rows.iterator();
                lastBatch = rows.size() < size;
            }
            if (!buffer.hasNext()) return null;
            return buffer.next();
        }
    }

    private static final class ValidateAndSaveEntryWriter implements ItemWriter<BalanceUpdateEntry> {
        private final Long importId;
        private final AccountBalanceQueryPort accountBalanceQueryPort;
        private final BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository;
        private final TransactionRunner transactionRunner;
        private final EntityManager entityManager;
        private final int txHoldSeconds;

        ValidateAndSaveEntryWriter(Long importId, AccountBalanceQueryPort accountBalanceQueryPort,
                                   BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository, TransactionRunner transactionRunner,
                                   EntityManager entityManager, int txHoldSeconds) {
            this.importId = importId;
            this.accountBalanceQueryPort = accountBalanceQueryPort;
            this.balanceUpdateEntryRepository = balanceUpdateEntryRepository;
            this.transactionRunner = transactionRunner;
            this.entityManager = entityManager;
            this.txHoldSeconds = txHoldSeconds;
        }

        @Override
        public void write(Chunk<? extends BalanceUpdateEntry> chunk) {
            var rows = chunk.getItems();
            if (rows.isEmpty()) return;
            // Remote/HTTP work runs before any transaction is opened.
            Map<Long, AccountBalanceSnapshot> snapshots = accountBalanceQueryPort.findByAccountIds(
                    rows.stream().map(BalanceUpdateEntry::getAccountId)
                            .filter(Objects::nonNull).distinct().toList());
            // Full-file fake_key validation: every batch checks its keys against all persisted
            // entries of this import, so duplicates split across batches are still found.
            transactionRunner.required("debcred:import:save-validation-results", () -> {
                var fakeKeys = rows.stream().map(BalanceUpdateEntry::getFakeKey)
                        .filter(Objects::nonNull).distinct().toList();
                Set<String> duplicateKeys = balanceUpdateEntryRepository.findDuplicateFakeKeys(importId, fakeKeys);
                for (BalanceUpdateEntry entry : rows) {
                    entry.validateForImport(duplicateKeys.contains(entry.getFakeKey()),
                            entry.getAccountId() == null ? null : snapshots.get(entry.getAccountId()));
                }
                balanceUpdateEntryRepository.saveImportValidationResults(rows);
                TransactionProfilingSupport.holdTransactionOpenForProfiling(entityManager, txHoldSeconds);
                System.out.println("__________DONE");
            });
        }

    }
}
