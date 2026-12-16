package com.miniecommerce.debcred.app.job;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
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
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Synchronous approval: validate, then atomically queue entries and either persist or send delivery. */
@Component
public class ApprovalJobSupport {
    private static final Logger log = LoggerFactory.getLogger(ApprovalJobSupport.class);
    private final AccountBalanceQueryPort accounts;
    private final BalanceUpdateImportRepositoryPort imports;
    private final BalanceUpdateEntryRepositoryPort entries;
    private final TransactionRunner transactions;

    public ApprovalJobSupport(AccountBalanceQueryPort accounts, BalanceUpdateImportRepositoryPort imports,
                              BalanceUpdateEntryRepositoryPort entries, TransactionRunner transactions) {
        this.accounts = accounts;
        this.imports = imports;
        this.entries = entries;
        this.transactions = transactions;
    }

    BalanceUpdateApprovalResult runApproval(ApproveBalanceUpdateCommand command, int batchSize,
                                            Consumer<List<BalanceUpdateEntry>> enqueue, String successMessage) {
        return runApproval(command, batchSize, enqueue, queued -> {}, successMessage);
    }

    @KeyTakeWay(type = KeyTakeWayType.FLOW,
            message = "Delivery differ by mode: outbox uses enqueue inside the QUEUED transaction; kafka direct uses publishAfterCommit after commit; poll passes no-op callbacks.")
    BalanceUpdateApprovalResult runApproval(ApproveBalanceUpdateCommand command, int batchSize,
                                            Consumer<List<BalanceUpdateEntry>> enqueue,
                                            Consumer<List<BalanceUpdateEntry>> publishAfterCommit,
                                            String successMessage) {
        if (batchSize < 1 || batchSize > 200) throw new IllegalArgumentException("Approval batch size must be 1..200");
        // DB: read the import and atomically claim it against concurrent approval requests.
        var header = claimImportForApproval(command.importId());
        try {
            for (int page = 0; ; page++) {
                // DB read: fixed pages include invalid rows; never regroup the good rows of a failed batch.
                var batch = entries.findPage(header.getId(), page, batchSize);
                if (batch.isEmpty()) break;
                try {
                    if (hasUnapprovableEntries(batch)) continue;
                    // HTTP -> account service, then DB write: persist validation results for this batch.
                    boolean accountAvailable = applyAccountValidation(batch);
                    transactions.requiresNew("debcred:approval:save-validation", () -> saveBatchOrThrow(batch));
                    if (!accountAvailable) {
                        recordImportError(header, "Account validation unavailable");
                        continue;
                    }
                    // After the commit, the in-memory statuses above are exactly what the DB now holds.
                    if (hasUnapprovableEntries(batch)) continue;
                    if (countWarnings(batch) > 0 && !command.warningSkip()) continue;
                    // One UPDATE ... RETURNING marks the whole page QUEUED in the database and
                    // hands back exactly the rows that now exist as QUEUED.
                    var queued = markValidatedPageQueued(header.getId(), batch, enqueue);
                    // Direct Kafka mode publishes only after the QUEUED transaction commits.
                    publishAfterCommit.accept(queued);
                } catch (RuntimeException error) {
                    recordImportError(header, "Batch " + page + " failed: " + error.getMessage());
                    log.warn("Approval batch {} failed for import {}; continuing with next batch",
                            page, header.getId(), error);
                }
            }
        } catch (RuntimeException error) {
            recordImportError(header, "Cannot read approval batches: " + error.getMessage());
            log.warn("Cannot read approval batches for import {}", header.getId(), error);
        }

        return finishApproval(header, command, successMessage);
    }

    /**
     * One UPDATE counts the entries, decides the status and writes it; the header is never loaded
     * and saved back, and the decision cannot be based on a stale count.
     */
    private BalanceUpdateApprovalResult finishApproval(BalanceUpdateImport header,
                                                       ApproveBalanceUpdateCommand command,
                                                       String successMessage) {
        String recordedError = header.getError();
        var outcome = imports.finishApproval(header.getId())
                .orElseThrow(() -> new AppException(ErrorCode.CONFLICT, "Import is no longer under approval"));

        boolean allProcessed = outcome.status() == BalanceUpdateImportStatus.APPROVE_SUCCEEDED;
        boolean invalid = outcome.invalidCount() > 0 || outcome.pendingCount() > 0;
        boolean needsConfirmation = outcome.processedCount() == 0 && outcome.warningCount() > 0
                && !invalid && recordedError == null && !command.warningSkip();
        String message = allProcessed ? successMessage : outcome.error();

        header.setStatus(outcome.status());
        header.setError(outcome.error());
        return new BalanceUpdateApprovalResult(header.getId(), allProcessed, needsConfirmation,
                invalid, outcome.warningCount(), outcome.processedCount(), message);
    }

    /** Eligibility check on the page already read from the DB; no second query is needed. */
    private boolean hasUnapprovableEntries(List<BalanceUpdateEntry> batch) {
        return batch.stream()
                .anyMatch(entry -> !BalanceUpdateEntry.approvableStatuses().contains(entry.getStatus()));
    }

    /**
     * Writes the QUEUED transition straight to the database: one UPDATE ... RETURNING covers the
     * whole validated page, and the returned rows are the ones Kafka may publish. The UPDATE locks
     * the matched rows, so nothing can change between the status check and the write; a smaller
     * result means the page no longer matches what approval validated, and the whole page rolls
     * back instead of publishing rows that were never validated together.
     */
    private List<BalanceUpdateEntry> markValidatedPageQueued(Long importId, List<BalanceUpdateEntry> validatedPage,
                                                            Consumer<List<BalanceUpdateEntry>> enqueue) {
        return transactions.requiresNew("debcred:approval:queue-entries", () -> {
            var queued = entries.markPageQueued(importId,
                    validatedPage.getFirst().getId(), validatedPage.getLast().getId());
            if (queued.size() != validatedPage.size()) {
                throw new IllegalStateException("Page changed after validation; approval is incomplete");
            }
            // Persist delivery intent in the SAME transaction as the QUEUED transition.
            enqueue.accept(queued);
            return queued;
        });
    }

    private long countWarnings(List<BalanceUpdateEntry> batch) {
        return batch.stream().filter(entry -> entry.getStatus() == BalanceUpdateEntryStatus.WARNING).count();
    }

    private void recordImportError(BalanceUpdateImport header, String error) {
        // Keep validation/enqueue failures on the import; Kafka delivery is tracked by the outbox.
        header.setError(error);
        transactions.requiresNew("debcred:approval:record-error",
                () -> imports.recordApprovalError(header.getId(), error));
    }

    private BalanceUpdateImport claimImportForApproval(Long importId) {
        if (importId == null || importId <= 0) throw new AppException(ErrorCode.BAD_REQUEST, "Require a positive importId");
        var header = imports.findById(importId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Balance update import not found"));
        if ((header.getStatus() != BalanceUpdateImportStatus.VALIDATE_SUCCEEDED
                && header.getStatus() != BalanceUpdateImportStatus.VALIDATE_FAILED)
                || !transactions.requiresNew("debcred:approval:claim", () -> imports.claimImportForApproval(header))) {
            throw new AppException(ErrorCode.CONFLICT, "Import is not ready or another approval has started");
        }
        header.markApprovalStarted();
        header.setVersion(header.getVersion() + 1);
        // The claim statement clears the error, so the in-memory header must follow.
        header.setError(null);
        return header;
    }

    /** HTTP check only; updates this batch in memory and does not publish anything. */
    private boolean applyAccountValidation(List<BalanceUpdateEntry> batch) {
        Map<Long, AccountBalanceSnapshot> snapshots;
        try {
            snapshots = accounts.findByAccountIds(batch.stream()
                    .map(BalanceUpdateEntry::getAccountId).distinct().toList());
        } catch (RuntimeException error) {
            log.warn("Account validation unavailable for import {}", batch.getFirst().getImportId(), error);
            for (var entry : batch) {
                entry.setStatus(BalanceUpdateEntryStatus.WARNING);
                entry.setErrorMessage("Account validation unavailable; retry approval");
            }
            return false;
        }
        for (var entry : batch) entry.validateForApproval(snapshots.get(entry.getAccountId()));
        return true;
    }

    private void saveBatchOrThrow(List<BalanceUpdateEntry> batch) {
        var saved = entries.saveApprovalEntryChanges(batch);
        if (saved.size() != batch.size()) {
            // Caller owns the transaction: one conflict rolls back the whole batch.
            throw new IllegalStateException("Entry version changed; entire batch rolled back");
        }
    }
}
