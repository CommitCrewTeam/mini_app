package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.common.transaction.TransactionRunner;
import com.miniecommerce.common.transaction.profiling.TransactionProfilingSupport;
import com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateEntryJdbcRepository;
import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.mapper.BalanceUpdateJpaMapper;
import com.miniecommerce.debcred.adapter.outbound.persistence.strategy.EntityManagerEntrySaveStrategy;
import com.miniecommerce.debcred.adapter.outbound.persistence.strategy.EntrySaveStrategy;
import com.miniecommerce.debcred.adapter.outbound.persistence.strategy.JdbcEntrySaveStrategy;
import com.miniecommerce.debcred.adapter.outbound.persistence.strategy.JpaEntrySaveStrategy;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import jakarta.persistence.EntityManager;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateEntryRepositoryAdapter implements BalanceUpdateEntryRepositoryPort {

    private static final Logger log = LoggerFactory.getLogger(BalanceUpdateEntryRepositoryAdapter.class);
    private static final List<String> PENDING =
            List.of(BalanceUpdateEntryStatus.PENDING_VALIDATION.name());
    private static final List<String> APPROVABLE =
            BalanceUpdateEntry.approvableStatuses().stream().map(Enum::name).toList();

    private final BalanceUpdateEntryJpaRepository repository;
    private final JdbcTemplate jdbcTemplate;
    private final BalanceUpdateEntryJdbcRepository entryJdbcRepository;
    private final BalanceUpdateJpaMapper mapper;
    private final EntrySaveStrategy<Long, BalanceUpdateEntry> jpaSaveStrategy;
    private final EntrySaveStrategy<Long, BalanceUpdateEntry> jdbcSaveStrategy;
    private final EntrySaveStrategy<Long, BalanceUpdateEntry> entityManagerSaveStrategy;
    private final TransactionRunner transactionRunner;
    private final EntityManager entityManager;
    private final int txHoldSeconds;
    private final String saveMode;

    public BalanceUpdateEntryRepositoryAdapter(BalanceUpdateEntryJpaRepository repository,
                                               BalanceUpdateJpaMapper mapper,
                                               JdbcTemplate jdbcTemplate,
                                               BalanceUpdateEntryJdbcRepository entryJdbcRepository,
                                               EntityManager entityManager,
                                               TransactionRunner transactionRunner,
                                               @Value("${app.import.entry-save-mode:entityManager}") String saveMode,
                                               @Value("${app.import.profile.tx-hold-seconds:10}") int txHoldSeconds) {
        this.repository = repository;
        this.jdbcTemplate = jdbcTemplate;
        this.entryJdbcRepository = entryJdbcRepository;
        this.mapper = mapper;
        this.transactionRunner = transactionRunner;
        this.entityManager = entityManager;
        this.txHoldSeconds = txHoldSeconds;
        this.saveMode = saveMode;
        this.jpaSaveStrategy = new JpaEntrySaveStrategy<Long, BalanceUpdateEntry>(repository, mapper::toEntity);
        this.jdbcSaveStrategy = new JdbcEntrySaveStrategy<Long, BalanceUpdateEntry>(jdbcTemplate,
                BalanceUpdateEntry.INSERT_IMPORTED_ENTRY, (param, entry) -> new Object[]{
                        param,
                        entry.getRowNumber(),
                        entry.getAccountId(),
                        entry.getDirection() == null ? null : entry.getDirection().name(),
                        entry.getAmount(),
                        entry.getCurrency(),
                        entry.getFakeKey(),
                        entry.getMatchVersion(),
                        entry.getStatus() == BalanceUpdateEntryStatus.INVALID ? "INVALID" : "PENDING_VALIDATION",
                        entry.getErrorMessage()});
        this.entityManagerSaveStrategy =
                new EntityManagerEntrySaveStrategy<Long, BalanceUpdateEntry>(entityManager, mapper::toEntity);
    }

    @Override
    public void saveImportedEntries(Long importId, List<? extends BalanceUpdateEntry> entries) {
        if ("jpa".equalsIgnoreCase(saveMode)) {
            transactionRunner.required("debcred:import:save-entries-jpa", () -> {
                jpaSaveStrategy.save(importId, entries);
                TransactionProfilingSupport.holdTransactionOpenForProfiling(entityManager, txHoldSeconds);
            });
        } else if ("entityManager".equalsIgnoreCase(saveMode)) {
            transactionRunner.required("debcred:import:save-entries-entityManager", () -> {
                entityManagerSaveStrategy.save(importId, entries);
                TransactionProfilingSupport.holdTransactionOpenForProfiling(entityManager, txHoldSeconds);
            });
        } else {
            transactionRunner.required("debcred:import:save-entries-jdbc", () -> {
                jdbcSaveStrategy.save(importId, entries);
//                TransactionProfilingSupport.holdTransactionOpenForProfiling(entityManager, txHoldSeconds);
            });
        }
        System.out.println("________________DONE");
    }

    @Override
    public List<BalanceUpdateEntry> markPageQueued(Long importId, long firstEntryId, long lastEntryId) {
        return entryJdbcRepository.markPageQueued(importId, firstEntryId, lastEntryId);
    }

    @Override
    public List<BalanceUpdateEntry> findPage(Long importId, int page, int size) {
        return repository.findByImportIdOrderByIdAsc(importId, PageRequest.of(page, size)).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public List<BalanceUpdateEntry> findPendingValidationEntries(Long importId, int size) {
        return findEntriesByStatus(importId, PENDING, size);
    }

    @Override
    public List<BalanceUpdateEntry> findApprovableEntries(Long importId, int size) {
        return findEntriesByStatus(importId, APPROVABLE, size);
    }

    @Override
    public long countByImportId(Long importId) {
        return repository.countByImportId(importId);
    }

    @Override
    public long countApprovableEntries(Long importId) {
        return repository.countByImportIdAndStatusIn(importId, APPROVABLE);
    }

    @Override
    public Set<String> findDuplicateFakeKeys(Long importId, Collection<String> fakeKeys) {
        if (fakeKeys.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(repository.findDuplicateFakeKeys(importId, fakeKeys));
    }

    @Override
    public void saveImportValidationResults(List<? extends BalanceUpdateEntry> entries) {
        updateEntriesIfVersionMatches(entries, PENDING);
    }

    @Override
    public List<BalanceUpdateEntry> saveApprovalEntryChanges(List<BalanceUpdateEntry> entries) {
        return updateEntriesIfVersionMatches(entries, APPROVABLE);
    }

    private List<BalanceUpdateEntry> findEntriesByStatus(Long importId, List<String> statuses, int size) {
        return repository.findByImportIdAndStatusInOrderByIdAsc(importId, statuses, PageRequest.of(0, size))
                .stream()
                .map(mapper::toDomain)
                .toList();
    }

    /**
     * One transaction per chunk; the affected-row count identifies individual version conflicts.
     */
    private List<BalanceUpdateEntry> updateEntriesIfVersionMatches(
            List<? extends BalanceUpdateEntry> rows, List<String> expectedStatuses) {
        List<BalanceUpdateEntry> saved = new ArrayList<>();
        for (BalanceUpdateEntry entry : rows) {
            int count = repository.updateEntryIfVersionMatches(entry.getId(), entry.getVersion(),
                    expectedStatuses, entry.getStatus().name(), entry.getMatchVersion(),
                    entry.getErrorMessage());
            if (count == 0) {
                log.warn("Skipped validation write for entry {}: version/status changed", entry.getId());
            } else if (count == 1) {
                entry.setVersion(entry.getVersion() + 1);
                saved.add(entry);
            } else {
                throw new IllegalStateException("Cannot verify optimistic update for entry " + entry.getId());
            }
        }
        return saved;
    }


    @Override
    public BalanceUpdateApprovalSummary summarizeStatuses(Long importId) {
        Map<String, Long> counts = repository.summarizeStatuses(importId).stream()
                .collect(Collectors.toMap(
                        BalanceUpdateEntryJpaRepository.StatusCount::getStatus,
                        BalanceUpdateEntryJpaRepository.StatusCount::getCnt));
        return summary(counts);
    }

    @Override
    public Map<Long, BalanceUpdateApprovalSummary> summarizeStatusesByImportIds(Collection<Long> importIds) {
        if (importIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, Map<String, Long>> countsByImport = repository.summarizeStatusesByImportIds(importIds).stream()
                .collect(Collectors.groupingBy(
                        BalanceUpdateEntryJpaRepository.ImportStatusCount::getImportId,
                        Collectors.toMap(
                                BalanceUpdateEntryJpaRepository.ImportStatusCount::getStatus,
                                BalanceUpdateEntryJpaRepository.ImportStatusCount::getCnt)));
        return countsByImport.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> summary(entry.getValue())));
    }


    private static BalanceUpdateApprovalSummary summary(Map<String, Long> counts) {
        return new BalanceUpdateApprovalSummary(
                counts.values().stream().mapToLong(Long::longValue).sum(),
                count(counts, BalanceUpdateEntryStatus.VALID),
                count(counts, BalanceUpdateEntryStatus.WARNING),
                count(counts, BalanceUpdateEntryStatus.INVALID),
                count(counts, BalanceUpdateEntryStatus.QUEUED),
                count(counts, BalanceUpdateEntryStatus.PENDING_VALIDATION));
    }

    private static long count(Map<String, Long> counts, BalanceUpdateEntryStatus status) {
        return counts.getOrDefault(status.name(), 0L);
    }
}
