package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.mapper.BalanceUpdateJpaMapper;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateEntryRepositoryAdapter implements BalanceUpdateEntryRepositoryPort {

    private final BalanceUpdateEntryJpaRepository repository;
    private final BalanceUpdateJpaMapper mapper;

    public BalanceUpdateEntryRepositoryAdapter(BalanceUpdateEntryJpaRepository repository,
            BalanceUpdateJpaMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public void saveAll(Long importId, List<BalanceUpdateEntry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        repository.saveAll(entries.stream().map(entry -> mapper.toEntity(importId, entry)).toList());
    }

    @Override
    public List<BalanceUpdateEntry> findPage(Long importId, int page, int size) {
        return repository.findByImportIdOrderByIdAsc(importId, PageRequest.of(page, size)).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public long countByImportId(Long importId) {
        return repository.countByImportId(importId);
    }

    @Override
    public List<BalanceUpdateEntry> findApprovable(Long importId) {
        return repository.findByImportIdAndStatusInOrderByIdAsc(importId,
                        approvableStatuses().stream().map(Enum::name).toList()).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public BalanceUpdateApprovalSummary summarizeStatuses(Long importId) {
        Map<String, Long> counts = repository.summarizeStatuses(importId).stream()
                .collect(Collectors.toMap(
                        BalanceUpdateEntryJpaRepository.StatusCount::getStatus,
                        BalanceUpdateEntryJpaRepository.StatusCount::getCnt));
        return new BalanceUpdateApprovalSummary(
                counts.values().stream().mapToLong(Long::longValue).sum(),
                count(counts, BalanceUpdateEntryStatus.VALID),
                count(counts, BalanceUpdateEntryStatus.WARNING),
                count(counts, BalanceUpdateEntryStatus.INVALID),
                count(counts, BalanceUpdateEntryStatus.QUEUED));
    }

    @Override
    public List<BalanceUpdateEntryStatus> approvableStatuses() {
        return BalanceUpdateEntry.approvableStatuses();
    }

    private static long count(Map<String, Long> counts, BalanceUpdateEntryStatus status) {
        return counts.getOrDefault(status.name(), 0L);
    }
}
