package com.miniecommerce.debcredworker.app.service;

import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.transaction.TransactionRunner;
import com.miniecommerce.debcredworker.app.port.inbound.ApplyBalanceUpdateUseCase;
import com.miniecommerce.debcredworker.app.port.outbound.AccountAdjustmentPort;
import com.miniecommerce.debcredworker.app.port.outbound.AdjustmentAttemptRepositoryPort;
import com.miniecommerce.debcredworker.app.port.outbound.BalanceUpdateEntryPort;
import com.miniecommerce.debcredworker.domain.AdjustmentAttempt;
import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentAttemptPage;
import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentAttemptView;
import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentOutcome;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Applies one coordinator execute command at a time, from Kafka (case 2) or the polling job
 * (case 1). The attempt row and the entry row live in the shared database.
 */
@Service
public class BalanceUpdateWorkerService implements ApplyBalanceUpdateUseCase {
    private static final Logger log = LoggerFactory.getLogger(BalanceUpdateWorkerService.class);
    private static final String OPERATION_KEY_PREFIX = "debcred:entry:";

    private final AdjustmentAttemptRepositoryPort attempts;
    private final BalanceUpdateEntryPort entries;
    private final AccountAdjustmentPort accountAdjustments;
    private final TransactionRunner transactions;

    public BalanceUpdateWorkerService(AdjustmentAttemptRepositoryPort attempts,
                                      BalanceUpdateEntryPort entries,
                                      AccountAdjustmentPort accountAdjustments,
                                      TransactionRunner transactions) {
        this.attempts = attempts;
        this.entries = entries;
        this.accountAdjustments = accountAdjustments;
        this.transactions = transactions;
    }

    @Override
    @FlowStep(flow = "balance_update_approval", id = "debcred.worker.apply",
            next = @FlowNext(step = "auth.account.adjust", via = FlowTransport.HTTP,
                    when = "Entry is claimed; POST /internal/v1/accounts/adjustments with entryId idempotency key"))
    public void apply(BalanceUpdateCommand command) {
        if (command == null || !command.isValid()) {
            log.warn("Dropping invalid balance update command: {}", command);
            return;
        }

        // First delivery inserts a PENDING attempt; a terminal attempt means this is a redelivery.
        if (isAlreadyProcessed(command)) {
            return;
        }

        AdjustmentOutcome outcome;
        try {
            // HTTP -> auth_service: POST /internal/v1/accounts/adjustments.
            // The service checks available funds and adjusts the balance atomically.
            // No local DB transaction is held while waiting for the response.
            outcome = transactions.outsideTransaction(
                    () -> accountAdjustments.adjust(command, OPERATION_KEY_PREFIX + command.entryId()));
        } catch (RuntimeException error) {
            String reason = rootMessage(error);
            log.warn("Adjustment for entry {} failed transiently: {}", command.entryId(), reason);
            // Persist the failure, then rethrow so Kafka redelivery retries. A retry overwrites a
            // FAILED row because only APPLIED/REJECTED are terminal.
            transactions.requiresNew("debcred:worker:mark-failed", () -> attempts.markFailed(command.entryId(), reason));
            throw error;
        }

        if (outcome.succeeded()) {
            // DB write: save the returned balance and mark both attempt and entry APPLIED.
            transactions.requiresNew("debcred:worker:mark-applied", () -> {
                attempts.markApplied(command.entryId(), outcome.balanceAfter());
                entries.markOutcome(command.entryId(), "APPLIED", null);
            });
            log.info("Applied {} {} {} for entry {}", command.direction(), command.amount(),
                    command.currency(), command.entryId());
        } else {
            // DB write: save the rejection returned by the account service.
            transactions.requiresNew("debcred:worker:mark-rejected", () -> {
                attempts.markRejected(command.entryId(), outcome.failureCode());
                entries.markOutcome(command.entryId(), "REJECTED", outcome.failureCode());
            });
            log.warn("Rejected entry {}: {}", command.entryId(), outcome.failureCode());
        }
    }

    /**
     * Inserts the attempt row on first delivery. If the row already exists, only terminal
     * attempts (APPLIED/REJECTED) are skipped; FAILED/PENDING stay retryable.
     */
    private boolean isAlreadyProcessed(BalanceUpdateCommand command) {
        boolean claimed = transactions.requiresNew("debcred:worker:claim", () -> attempts.claim(command));
        if (claimed) {
            return false;
        }
        AdjustmentAttempt existing = attempts.findById(command.entryId()).orElse(null);
        if (existing == null || !existing.isTerminal()) {
            return false;
        }
        log.debug("Entry {} already {}; skipping redelivery", command.entryId(), existing.getStatus());
        return true;
    }

    @Override
    public AdjustmentAttemptView get(Long entryId) {
        if (entryId == null || entryId <= 0) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Require a positive entryId");
        }
        return attempts.findById(entryId)
                .map(AdjustmentAttempt::toView)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Adjustment attempt not found"));
    }

    @Override
    public AdjustmentAttemptPage listByImport(Long importId, int page, int size) {
        if (importId == null || importId <= 0 || page < 0 || size < 1 || size > 100) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Require a positive importId, page >= 0 and size between 1 and 100");
        }
        List<AdjustmentAttemptView> content = attempts.findByImportId(importId, page, size).stream()
                .map(AdjustmentAttempt::toView)
                .toList();
        long total = attempts.countByImportId(importId);
        return AdjustmentAttemptPage.of(content, page, size, total);
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        String message = current.getMessage();
        return message == null ? current.getClass().getSimpleName() : message;
    }
}
