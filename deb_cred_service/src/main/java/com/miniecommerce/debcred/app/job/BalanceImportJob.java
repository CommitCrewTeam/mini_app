package com.miniecommerce.debcred.app.job;

import static com.miniecommerce.debcred.app.job.BalanceJobConstants.IMPORT_JOB;
import static com.miniecommerce.debcred.app.job.BalanceJobConstants.IMPORT_STEP;
import static com.miniecommerce.debcred.app.job.BalanceJobConstants.VALIDATION_STEP;

import com.miniecommerce.common.batch.SpringBatchSupport.JobLifeCycle;
import com.miniecommerce.common.batch.SpringBatchSupport.StepLifeCycle;
import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.batch.SpringBatchSupport.BatchFileLifecycle;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.common.transaction.TransactionRunner;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateSourceRow;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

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
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Lazy;
import org.springframework.core.io.FileSystemResource;
import org.springframework.stereotype.Component;

/**
 * CSV import pipeline: read and save entries, then run the shared validation step.
 */
@Component
public class BalanceImportJob {

    private final BatchJobSubmitter batchJobSubmitter;
    /**
     * Created by {@link #buildImportThenValidationPipeline}.
     */
    private final Job importPipeline;
    private final BalanceUpdateImportRepositoryPort balanceUpdateImportRepository;
    private final BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository;
    private final TransactionRunner transactionRunner;
    private final BatchFileLifecycle fileLifecycle;
    private final DelimitedLineTokenizer csvTokenizer = new DelimitedLineTokenizer();
    /**
     * Spring Batch must not own a database transaction; boundaries live in TransactionRunner.
     */
    private final ResourcelessTransactionManager stepTransactions = new ResourcelessTransactionManager();

    public BalanceImportJob(@Qualifier("balanceImportSubmitter") BatchJobSubmitter batchJobSubmitter,
                            @Lazy @Qualifier(IMPORT_JOB) Job importPipeline,
                            BalanceUpdateImportRepositoryPort balanceUpdateImportRepository,
                            BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository, TransactionRunner transactionRunner, FileUtil files) {
        this.batchJobSubmitter = batchJobSubmitter;
        this.importPipeline = importPipeline;
        this.balanceUpdateImportRepository = balanceUpdateImportRepository;
        this.balanceUpdateEntryRepository = balanceUpdateEntryRepository;
        this.transactionRunner = transactionRunner;
        this.fileLifecycle = new BatchFileLifecycle(files);
        csvTokenizer.setNames("account_id", "direction", "amount", "currency");
    }

    /**
     * Submission transfers ownership of the staged file to the background job.
     */
    public JobExecution submitImport(Long importId, Path inputFile) {
        return batchJobSubmitter.submitJob(importPipeline, new JobParametersBuilder()
                        .addLong("importId", importId)
                        .addString("inputFile", inputFile.toAbsolutePath().toString())
                        .toJobParameters(),
                fileLifecycle.createSubmissionFailureHandler(inputFile,
                        () -> transactionRunner.required("debcred:import:mark-upload-failed",
                                () -> balanceUpdateImportRepository.findById(importId).ifPresent(header -> {
                                    header.markUploadFailed("Cannot start import job");
                                    balanceUpdateImportRepository.save(header);
                                }))));
    }

    // --- pipeline-end side effects -------------------------------------------------------

    void finishImportPipeline(JobExecution execution) {
        fileLifecycle.saveJobResultAndDeleteInputFile(execution,
                () -> transactionRunner.required("debcred:import:finish", () -> {
                    var params = execution.getJobParameters();
                    var importId = params.getLong("importId");
                    var completed = JobLifeCycle.isJobCompleted(execution);
                    var uploadStepCompleted = StepLifeCycle.isStepCompleted(execution, IMPORT_STEP);
                    var error = JobLifeCycle.getJobFailureMessage(execution);
                    balanceUpdateImportRepository.findById(importId).ifPresent(header -> {
                        boolean validationPhase = uploadStepCompleted
                                || header.getStatus() == BalanceUpdateImportStatus.VALIDATE_IN_PROGRESS;
                        var summary = balanceUpdateEntryRepository.summarizeStatuses(importId);
                        header.applyUploadResult(summary.totalEntries(), summary.validEntries(),
                                summary.warningEntries(), summary.invalidEntries(), null);
                        if (!completed) {
                            if (validationPhase) header.markValidationFailed(error);
                            else header.markUploadFailed(error);
                        } else if (summary.pendingEntries() > 0) {
                            header.markValidationFailed("Some rows remain pending; validation is incomplete");
                        }
                        balanceUpdateImportRepository.save(header);
                    });
                }));
    }

    /**
     * Pipeline: {@link #buildImportEntriesStep} then
     * {@link BalanceValidationJob#buildValidationEntriesStep}, then {@link #finishImportPipeline}.
     */
    @Bean(IMPORT_JOB)
    public Job buildImportThenValidationPipeline(JobRepository batchJobRepository,
                                                 @Qualifier(IMPORT_STEP) Step importEntriesStep,
                                                 @Qualifier(VALIDATION_STEP) Step validateEntriesStep) {
        return new JobBuilder(IMPORT_JOB, batchJobRepository).preventRestart()
                .listener(JobLifeCycle.afterJobFactory(this::finishImportPipeline))
                .start(importEntriesStep).next(validateEntriesStep).build();
    }

    // --- upload step --------------------------------------------------------------------

    @Bean
    @StepScope
    public FlatFileItemReader<BalanceUpdateSourceRow> readImportCsvRows(
            @Value("#{jobParameters['inputFile']}") String inputFile) {
        return new FlatFileItemReaderBuilder<BalanceUpdateSourceRow>()
                .name("readImportCsvRows")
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
    public ItemProcessor<BalanceUpdateSourceRow, BalanceUpdateEntry> convertCsvRowToImportEntry() {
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
    public ItemWriter<BalanceUpdateEntry> saveImportedEntryChunk(
            @Value("#{jobParameters['importId']}") Long importId, BalanceUpdateEntryRepositoryPort balanceUpdateEntryRepository) {
        return chunk -> transactionRunner.required("debcred:import:save-entries",
                () -> balanceUpdateEntryRepository.saveImportedEntries(importId, chunk.getItems()));
    }

    /**
     * Reads via {@link #readImportCsvRows}, maps via {@link #convertCsvRowToImportEntry},
     * then persists via {@link #saveImportedEntryChunk}.
     */
    @Bean(IMPORT_STEP)
    public Step buildImportEntriesStep(JobRepository batchJobRepository,
                                       @Qualifier("readImportCsvRows") FlatFileItemReader<BalanceUpdateSourceRow> importCsvReader,
                                       @Qualifier("convertCsvRowToImportEntry") ItemProcessor<BalanceUpdateSourceRow, BalanceUpdateEntry> csvRowProcessor,
                                       @Qualifier("saveImportedEntryChunk") ItemWriter<BalanceUpdateEntry> importedEntryWriter,
                                       @Value("${app.import.batch-size:10}") int size) {
        return new StepBuilder(IMPORT_STEP, batchJobRepository)
                .<BalanceUpdateSourceRow, BalanceUpdateEntry>chunk(size, stepTransactions)
                .reader(importCsvReader).processor(csvRowProcessor).writer(importedEntryWriter)
                .build();
    }

}
