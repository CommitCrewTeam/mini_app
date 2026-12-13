package com.miniecommerce.debcred.app.job;

import com.miniecommerce.common.batch.SpringBatchSupport.JobLifeCycle;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.transaction.TransactionRunner;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.item.ItemReader;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;

/** Shared approval pipeline and rules; each mode supplies its queue writer. */
@Component
public class ApprovalJobSupport {
    private static final Logger log = LoggerFactory.getLogger(ApprovalJobSupport.class);
    private final AccountBalanceQueryPort accounts;
    private final BalanceUpdateImportRepositoryPort imports;
    private final BalanceUpdateEntryRepositoryPort entries;
    private final TransactionRunner transactions;
    private final JobLauncher launcher;
    private final JobRepository repository;

    public ApprovalJobSupport(AccountBalanceQueryPort accounts,
            BalanceUpdateImportRepositoryPort imports, BalanceUpdateEntryRepositoryPort entries,
            TransactionRunner transactions, JobLauncher launcher, JobRepository repository) {
        this.accounts = accounts;
        this.imports = imports;
        this.entries = entries;
        this.transactions = transactions;
        this.launcher = launcher;
        this.repository = repository;
    }

    static final class Context {
        final ApproveBalanceUpdateCommand command;
        final BalanceUpdateImport header;
        final long expected;
        long validated;
        long conflicts;
        long warnings;
        long queued;
        boolean unavailable;
        boolean allowQueue;
        boolean invalid;
        String message;
        String failure;
        String successMessage;
        BalanceUpdateApprovalResult result;

        Context(ApproveBalanceUpdateCommand command, BalanceUpdateImport header, long expected) {
            this.command = command;
            this.header = header;
            this.expected = expected;
        }
    }

    Context startApproval(ApproveBalanceUpdateCommand command) {
        Long id = command.importId();
        if (id == null || id <= 0) throw new AppException(ErrorCode.BAD_REQUEST, "Require a positive importId");
        BalanceUpdateImport header = imports.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Balance update import not found"));
        if (header.getStatus() != BalanceUpdateImportStatus.VALIDATE_SUCCEEDED) {
            throw new AppException(ErrorCode.CONFLICT, "Import is not ready for approval");
        }
        long expected = entries.countApprovableEntries(id);
        if (!transactions.requiresNew("debcred:approval:claim",
                () -> imports.claimImportForApproval(header))) {
            throw new AppException(ErrorCode.CONFLICT, "Import is not ready or another approval has started");
        }
        header.markApprovalStarted();
        header.setVersion(header.getVersion() + 1);
        return new Context(command, header, expected);
    }

    void validateApprovalEntries(List<BalanceUpdateEntry> rows, Context context) {
        Map<Long, AccountBalanceSnapshot> snapshots;
        try {
            // Remote/HTTP work runs before any transaction is opened.
            snapshots = accounts.findByAccountIds(rows.stream().map(BalanceUpdateEntry::getAccountId)
                    .distinct().toList());
        } catch (RuntimeException error) {
            log.warn("Account validation unavailable for import {}", context.header.getId(), error);
            context.unavailable = true;
            for (BalanceUpdateEntry row : rows) {
                row.setStatus(BalanceUpdateEntryStatus.WARNING);
                row.setErrorMessage("Account validation unavailable; retry approval");
            }
            saveApprovalValidationResults(rows, context);
            return;
        }
        for (BalanceUpdateEntry row : rows) row.validateForApproval(snapshots.get(row.getAccountId()));
        saveApprovalValidationResults(rows, context);
    }

    private void saveApprovalValidationResults(List<BalanceUpdateEntry> rows, Context context) {
        var saved = transactions.required("debcred:approval:save-validation-results",
                () -> entries.saveApprovalEntryChanges(rows));
        context.validated += rows.size();
        context.conflicts += rows.size() - saved.size();
    }

    void evaluateApprovalEligibility(Context context) {
        var summary = entries.summarizeStatuses(context.header.getId());
        context.warnings = summary.warningEntries();
        if (context.validated != context.expected || context.conflicts > 0) {
            context.message = "Some entries were locked or changed concurrently; retry approval";
        } else if (context.expected == 0 || summary.invalidEntries() > 0 || entries.countPendingValidationEntries(context.header.getId()) > 0) {
            context.invalid = true;
            context.message = "Import has invalid or unvalidated entries, or no approvable entries";
        } else if (context.unavailable) {
            // warningSkip acknowledges balance drift; it cannot bypass an unavailable account check.
            context.message = "Account validation unavailable; retry approval";
        } else if (context.warnings > 0 && !context.command.warningSkip()) {
            context.message = context.warnings + " entries changed since upload; resend with warningSkip=true to approve";
        } else {
            context.allowQueue = true;
        }
    }

    List<BalanceUpdateEntry> queueApprovedEntries(List<BalanceUpdateEntry> rows, Context context) {
        rows.forEach(BalanceUpdateEntry::markQueued);
        var saved = transactions.requiresNew("debcred:approval:queue-entries",
                () -> entries.saveApprovalEntryChanges(rows));
        context.queued += saved.size();
        context.conflicts += rows.size() - saved.size();
        return saved;
    }

    Job createApprovalJob(Context context, String mode, int batchSize,
            PlatformTransactionManager transactions, Consumer<List<BalanceUpdateEntry>> queueEntries) {
        var validate = new StepBuilder("validate" + mode + "Approval", repository)
                .<BalanceUpdateEntry, BalanceUpdateEntry>chunk(batchSize, transactions)
                .reader(new ApprovalReader(context, batchSize, false))
                .writer(chunk -> {
                    if (!chunk.isEmpty()) validateApprovalEntries(new ArrayList<>(chunk.getItems()), context);
                })
                .build();
        var gate = new StepBuilder("check" + mode + "Approval", repository)
                .tasklet((contribution, chunkContext) -> {
                    evaluateApprovalEligibility(context);
                    return RepeatStatus.FINISHED;
                }, transactions)
                .build();
        var queue = new StepBuilder("queue" + mode + "Approval", repository)
                .<BalanceUpdateEntry, BalanceUpdateEntry>chunk(batchSize, transactions)
                .reader(new ApprovalReader(context, batchSize, true))
                .writer(chunk -> {
                    if (!chunk.isEmpty()) queueEntries.accept(new ArrayList<>(chunk.getItems()));
                })
                .build();
        return new JobBuilder("approve" + mode + "BalanceUpdates", repository).preventRestart()
                .listener(JobLifeCycle.afterJobFactory(execution -> finishApproval(execution, context)))
                .start(validate).next(gate).next(queue).build();
    }

    private final class ApprovalReader implements ItemReader<BalanceUpdateEntry> {
        private final Context context;
        private final int batchSize;
        private final boolean queuePhase;
        private int page;
        private boolean lastBatch;
        private Iterator<BalanceUpdateEntry> buffer = List.<BalanceUpdateEntry>of().iterator();

        ApprovalReader(Context context, int batchSize, boolean queuePhase) {
            this.context = context;
            this.batchSize = batchSize;
            this.queuePhase = queuePhase;
        }

        @Override
        public BalanceUpdateEntry read() {
            if (queuePhase && !context.allowQueue) return null;
            while (!buffer.hasNext()) {
                if (lastBatch) return null;
                var rows = queuePhase
                        ? entries.findApprovableEntries(context.header.getId(), batchSize)
                        : entries.findPage(context.header.getId(), page++, batchSize);
                lastBatch = rows.size() < batchSize;
                buffer = rows.stream()
                        .filter(row -> row.getStatus() == BalanceUpdateEntryStatus.VALID
                                || row.getStatus() == BalanceUpdateEntryStatus.WARNING)
                        .iterator();
            }
            return buffer.next();
        }
    }

    BalanceUpdateApprovalResult executeApprovalJob(Job job, Context context, String successMessage) {
        context.successMessage = successMessage;
        JobExecution execution = null;
        try {
            execution = launcher.run(job, new JobParametersBuilder()
                    .addLong("importId", context.header.getId())
                    .addString("attempt", java.util.UUID.randomUUID().toString()).toJobParameters());
            if (!JobLifeCycle.isJobCompleted(execution)) {
                context.failure = "Approval job failed; " + context.queued + " entries were queued before failure";
                log.warn("Approval job failed for import {}: {}", context.header.getId(), execution.getAllFailureExceptions());
            }
        } catch (Exception error) {
            context.failure = "Cannot complete approval job; " + context.queued + " entries were queued";
            log.warn("Approval failed for import {}", context.header.getId(), error);
        } finally {
            if (execution != null) {
                try {
                    repository.deleteJobInstance(execution.getJobInstance());
                } catch (RuntimeException error) {
                    log.warn("Cannot clean approval metadata for import {}", context.header.getId(), error);
                }
            }
        }
        if (context.result == null) finishApproval(execution, context);
        return context.result;
    }

    void finishApproval(JobExecution execution, Context context) {
        transactions.required("debcred:approval:finish", () -> {
            if (execution == null || !JobLifeCycle.isJobCompleted(execution)) {
                context.failure = "Approval job failed; " + context.queued + " entries were queued before failure";
            }
            var summary = entries.summarizeStatuses(context.header.getId());
            long pending = entries.countPendingValidationEntries(context.header.getId());
            // Workers may already have moved QUEUED entries to APPLIED or REJECTED.
            boolean allSubmitted = summary.totalEntries() > 0
                    && summary.totalEntries() == context.expected && pending == 0
                    && summary.validEntries() == 0 && summary.warningEntries() == 0
                    && summary.invalidEntries() == 0;
            boolean applied = context.allowQueue && context.failure == null
                    && context.conflicts == 0 && context.queued == context.expected && allSubmitted;
            boolean needsConfirmation = context.failure == null && !context.allowQueue && !context.invalid && !context.unavailable
                    && context.conflicts == 0 && context.validated == context.expected
                    && context.warnings > 0 && !context.command.warningSkip();
            if (applied) {
                context.header.markApprovalSucceeded();
                context.message = context.successMessage;
            } else if (context.failure != null) {
                context.header.setStatus(BalanceUpdateImportStatus.APPROVE_FAILED);
                context.header.setError(context.failure);
                context.message = context.failure;
            } else if (context.invalid) {
                context.header.markApprovalValidationFailed(context.message);
            } else {
                if (context.allowQueue) {
                    context.message = "Some entries were locked or changed concurrently; " + context.queued
                            + " entries queued; approval is incomplete";
                    context.header.setStatus(BalanceUpdateImportStatus.APPROVE_FAILED);
                    context.header.setError(context.message);
                } else if (pending > 0 || !BalanceUpdateImport.isValidationValid(summary.totalEntries(),
                        summary.validEntries(), summary.warningEntries(), summary.invalidEntries())) {
                    context.invalid = true;
                    context.message = "Approval ended with invalid or unvalidated entries";
                    context.header.markApprovalValidationFailed(context.message);
                    needsConfirmation = false;
                } else {
                    context.header.markWarningsUnconfirmed(context.message);
                }
            }
            imports.save(context.header);
            context.result = new BalanceUpdateApprovalResult(context.header.getId(), applied, needsConfirmation,
                    context.invalid, context.warnings, context.queued, context.message);
        });
    }
}
