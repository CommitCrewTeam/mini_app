package com.miniecommerce.debcred.app.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.command.ImportBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.command.ListBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.mapper.BalanceUpdateListMapper;
import com.miniecommerce.debcred.app.port.inbound.BalanceUpdateUseCase;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateDetail;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdatePage;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateStat;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import com.miniecommerce.debcred.domain.event.BalanceUpdateCommand;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BalanceUpdateApplicationService implements BalanceUpdateUseCase {
    private static final Logger log = LoggerFactory.getLogger(BalanceUpdateApplicationService.class);
    private static final int BALANCE_BATCH_SIZE = 200;
    private static final int MAX_PAGE_SIZE = 100;

    private final BalanceUpdateImportRepositoryPort imports;
    private final BalanceUpdateEntryRepositoryPort entries;
    private final AccountBalanceQueryPort accountBalances;
    private final BalanceUpdateListMapper listMapper;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper mapper;
    private final String workerMode;
    private final String executeTopic;

    public BalanceUpdateApplicationService(
            BalanceUpdateImportRepositoryPort imports,
            BalanceUpdateEntryRepositoryPort entries,
            AccountBalanceQueryPort accountBalances,
            BalanceUpdateListMapper listMapper,
            KafkaTemplate<String, String> kafkaTemplate,
            ObjectMapper mapper,
            @Value("${app.worker.mode:poll}") String workerMode,
            @Value("${app.kafka.topics.execute-command}") String executeTopic) {
        this.imports = imports;
        this.entries = entries;
        this.accountBalances = accountBalances;
        this.listMapper = listMapper;
        this.kafkaTemplate = kafkaTemplate;
        this.mapper = mapper;
        this.workerMode = workerMode;
        this.executeTopic = executeTopic;
    }

    /**
     * Upload is synchronous: parse rows, snapshot the authoritative balance versions, validate,
     * persist entries and the header counts in one request. Each repository call is transactional
     * on its own so a failed balance lookup can still persist an UPLOAD_FAILED header.
     */
    @Override
    public Long importFile(ImportBalanceUpdatesCommand command) {
        if (command.rows() == null || command.rows().isEmpty()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "The uploaded file has no data rows");
        }
        BalanceUpdateImport balanceImport = imports.save(
                BalanceUpdateImport.uploading(command.originalFilename()));
        try {
            List<BalanceUpdateEntry> parsed = command.rows().stream()
                    .map(row -> BalanceUpdateEntry.fromRow(row.rowNumber(), row))
                    .toList();
            Map<Long, AccountBalanceSnapshot> snapshots = loadBalances(parsed);

            for (BalanceUpdateEntry entry : parsed) {
                entry.setImportId(balanceImport.getId());
                // Allow duplicate account_id rows (used for contention/load scenarios).
                entry.validateForImport(false, snapshotFor(snapshots, entry));
            }
            entries.saveAll(balanceImport.getId(), parsed);

            BalanceUpdateApprovalSummary summary = summarize(parsed);
            balanceImport.applyUploadResult(summary.totalEntries(), summary.validEntries(),
                    summary.warningEntries(), summary.invalidEntries(), null);
            imports.save(balanceImport);
            return balanceImport.getId();
        } catch (RuntimeException error) {
            log.error("Balance update import {} failed", balanceImport.getId(), error);
            balanceImport.markUploadFailed(rootMessage(error));
            imports.save(balanceImport);
            throw new AppException(ErrorCode.BAD_GATEWAY,
                    "Cannot validate balance updates: " + rootMessage(error), error);
        }
    }

    /**
     * Approval re-reads live balance versions against the upload baseline. Changed versions become
     * WARNING and require {@code warningSkip}; missing/mismatched accounts make the whole approval
     * fail. Expected rejections are returned (not thrown) so the persisted statuses survive.
     */
    @Override
    @Transactional
    public BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command) {
        Long importId = command.importId();
        if (importId == null || importId <= 0) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Require a positive importId");
        }
        BalanceUpdateImport balanceImport = requireImport(importId);
        if (balanceImport.getStatus() != BalanceUpdateImportStatus.VALIDATE_SUCCEEDED) {
            throw new AppException(ErrorCode.CONFLICT, "Import cannot be approved from status "
                    + balanceImport.getStatus());
        }
        // Everything below commits in one transaction, so only the final header/entry state is
        // saved once per aggregate. Saving twice would merge with a stale optimistic-lock version.
        balanceImport.markApprovalStarted();

        List<BalanceUpdateEntry> approvable = entries.findApprovable(importId);
        if (approvable.isEmpty()) {
            return reject(balanceImport, List.of(), "Import has no approvable entries",
                    false, true, 0, balanceImport::markApprovalValidationFailed);
        }

        Map<Long, AccountBalanceSnapshot> snapshots = loadBalances(approvable);
        for (BalanceUpdateEntry entry : approvable) {
            entry.validateForApproval(snapshotFor(snapshots, entry));
        }

        BalanceUpdateApprovalSummary summary = summarize(approvable);
        if (summary.invalidEntries() > 0) {
            String message = summary.invalidEntries() + " entries became invalid at approval";
            return reject(balanceImport, approvable, message, false, true,
                    summary.warningEntries(), balanceImport::markApprovalValidationFailed);
        }
        if (summary.warningEntries() > 0 && !command.warningSkip()) {
            String message = summary.warningEntries()
                    + " entries changed since upload; resend with warningSkip=true to approve";
            return reject(balanceImport, approvable, message, true, false,
                    summary.warningEntries(), balanceImport::markWarningsUnconfirmed);
        }

        for (BalanceUpdateEntry entry : approvable) {
            entry.markQueued();
            if (isKafkaMode()) {
                publishToKafka(importId, entry);
            }
        }
        entries.saveAll(importId, approvable);
        balanceImport.markApprovalSucceeded();
        imports.save(balanceImport);
        return new BalanceUpdateApprovalResult(importId, true, false, false, 0, approvable.size(),
                isKafkaMode() ? "Balance updates published to Kafka"
                        : "Balance updates queued for polling");
    }

    /**
     * Persists a rejected approval (entry states + header status) and returns the expected
     * rejection result, so callers stay free of repeated save/mark/save blocks.
     */
    private BalanceUpdateApprovalResult reject(BalanceUpdateImport balanceImport,
            List<BalanceUpdateEntry> toSave, String message, boolean requiresWarningConfirmation,
            boolean validationFailed, long warningCount, Consumer<String> headerTransition) {
        if (!toSave.isEmpty()) {
            entries.saveAll(balanceImport.getId(), toSave);
        }
        headerTransition.accept(message);
        imports.save(balanceImport);
        return new BalanceUpdateApprovalResult(balanceImport.getId(), false,
                requiresWarningConfirmation, validationFailed, warningCount, 0, message);
    }

    /**
     * Case 2: publish the execute command straight to Kafka (no outbox). The worker consumes and
     * applies it. Case 1 (poll) leaves the entry QUEUED for the worker to pick up from the shared DB.
     */
    private void publishToKafka(Long importId, BalanceUpdateEntry entry) {
        BalanceUpdateCommand command = BalanceUpdateCommand.of(importId, entry.getId(),
                entry.getAccountId(), entry.getDirection().name(), entry.getAmount(), entry.getCurrency());
        kafkaTemplate.send(executeTopic, String.valueOf(entry.getId()), toJson(command));
    }

    private String toJson(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException error) {
            throw new IllegalStateException("Cannot serialize balance update command", error);
        }
    }

    private boolean isKafkaMode() {
        return "kafka".equalsIgnoreCase(workerMode);
    }

    @Override
    public BalanceUpdateDetail getDetail(Long importId, int page, int size) {
        if (importId == null || importId <= 0) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "Require positive importId, page >= 0 and size between 1 and 100");
        }
        requirePage(page, size, "Require positive importId, page >= 0 and size between 1 and 100");
        BalanceUpdateImport header = requireImport(importId);
        List<BalanceUpdateEntry> content = entries.findPage(importId, page, size);
        long total = entries.countByImportId(importId);
        return new BalanceUpdateDetail(header, content, page, size, total, (total + size - 1) / size);
    }

    @Override
    public BalanceUpdateStat getStat(Long importId) {
        BalanceUpdateImport header = requireImport(importId);
        BalanceUpdateApprovalSummary summary = entries.summarizeStatuses(importId);
        return new BalanceUpdateStat(summary.totalEntries(), summary.invalidEntries(),
                summary.validEntries(), summary.warningEntries(), summary.queuedEntries(),
                header.getStatus(), header.getUploadFileName());
    }

    @Override
    public BalanceUpdatePage list(ListBalanceUpdatesCommand command) {
        requirePage(command.page(), command.size(),
                "Require page >= 0 and size between 1 and 100");
        var content = imports.findPage(command.filters(), command.page(), command.size()).stream()
                .map(listMapper::toListItem)
                .toList();
        long total = imports.count(command.filters());
        return BalanceUpdatePage.of(content, command.page(), command.size(), total);
    }

    private static void requirePage(int page, int size, String message) {
        if (page < 0 || size < 1 || size > MAX_PAGE_SIZE) {
            throw new AppException(ErrorCode.BAD_REQUEST, message);
        }
    }

    private BalanceUpdateImport requireImport(Long importId) {
        return imports.findById(importId)
                .orElseThrow(() -> new AppException(ErrorCode.NOT_FOUND, "Balance update import not found"));
    }

    private Map<Long, AccountBalanceSnapshot> loadBalances(List<BalanceUpdateEntry> list) {
        List<Long> ids = list.stream()
                .map(BalanceUpdateEntry::getAccountId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        Map<Long, AccountBalanceSnapshot> result = new HashMap<>();
        for (int start = 0; start < ids.size(); start += BALANCE_BATCH_SIZE) {
            result.putAll(accountBalances.findByAccountIds(
                    ids.subList(start, Math.min(start + BALANCE_BATCH_SIZE, ids.size()))));
        }
        return result;
    }

    private static AccountBalanceSnapshot snapshotFor(Map<Long, AccountBalanceSnapshot> snapshots,
            BalanceUpdateEntry entry) {
        Long accountId = entry.getAccountId();
        return accountId == null ? null : snapshots.get(accountId);
    }

    private static BalanceUpdateApprovalSummary summarize(List<BalanceUpdateEntry> list) {
        return new BalanceUpdateApprovalSummary(list.size(),
                count(list, BalanceUpdateEntryStatus.VALID),
                count(list, BalanceUpdateEntryStatus.WARNING),
                count(list, BalanceUpdateEntryStatus.INVALID),
                count(list, BalanceUpdateEntryStatus.QUEUED));
    }

    private static long count(List<BalanceUpdateEntry> list, BalanceUpdateEntryStatus status) {
        return list.stream().filter(entry -> entry.getStatus() == status).count();
    }

    private static String rootMessage(Throwable error) {
        Throwable current = error;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current.getMessage() == null ? current.getClass().getSimpleName() : current.getMessage();
    }
}
