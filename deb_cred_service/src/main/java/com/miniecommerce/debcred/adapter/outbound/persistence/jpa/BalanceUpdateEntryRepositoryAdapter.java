package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.mapper.BalanceUpdateJpaMapper;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import java.util.List;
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
    public BalanceUpdateApprovalSummary summarizeForApproval(Long importId) {
        return summarizeStatuses(importId);
    }

    @Override
    public BalanceUpdateApprovalSummary summarizeStatuses(Long importId) {
        var counts = repository.summarizeStatuses(importId);
        long total = counts.stream().mapToLong(BalanceUpdateEntryJpaRepository.StatusCount::getCnt).sum();
        long valid = count(counts, BalanceUpdateEntryStatus.VALID);
        long warning = count(counts, BalanceUpdateEntryStatus.WARNING);
        long invalid = count(counts, BalanceUpdateEntryStatus.INVALID);
        long queued = count(counts, BalanceUpdateEntryStatus.QUEUED);
        return new BalanceUpdateApprovalSummary(total, valid, warning, invalid, queued);
    }

    @Override
    public List<BalanceUpdateEntryStatus> approvableStatuses() {
        return BalanceUpdateEntry.approvableStatuses();
    }

    private static long count(List<BalanceUpdateEntryJpaRepository.StatusCount> counts,
            BalanceUpdateEntryStatus status) {
        return counts.stream()
                .filter(row -> status.name().equals(row.getStatus()))
                .mapToLong(BalanceUpdateEntryJpaRepository.StatusCount::getCnt)
                .sum();
    }
}
