package com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa.mapper.AdjustmentAttemptJpaMapper;
import com.miniecommerce.debcredworker.app.port.outbound.AdjustmentAttemptRepositoryPort;
import com.miniecommerce.debcredworker.domain.AdjustmentAttempt;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

import java.util.List;
import java.util.Optional;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Repository;

@Repository
public class AdjustmentAttemptRepositoryAdapter implements AdjustmentAttemptRepositoryPort {

    private static final int MAX_FAILURE_CODE = 200;

    private final AdjustmentAttemptJpaRepository repository;
    private final AdjustmentAttemptJpaMapper mapper;

    public AdjustmentAttemptRepositoryAdapter(AdjustmentAttemptJpaRepository repository,
                                              AdjustmentAttemptJpaMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public boolean claim(BalanceUpdateCommand command) {
        return repository.insertIfAbsent(command.entryId(), command.messageId(), command.importId(),
                command.accountId(), command.direction(), command.amount(), command.currency()) > 0;
    }

    @Override
    public Optional<AdjustmentAttempt> findById(Long entryId) {
        return repository.findById(entryId).map(mapper::toDomain);
    }

    @Override
    public void markApplied(Long entryId, Long balanceAfter) {
        repository.updateOutcome(entryId, "APPLIED", null, balanceAfter);
    }

    @Override
    public void markRejected(Long entryId, String failureCode) {
        repository.updateOutcome(entryId, "REJECTED", truncate(failureCode), null);
    }

    @Override
    public void markFailed(Long entryId, String failureCode) {
        repository.updateOutcome(entryId, "FAILED", truncate(failureCode), null);
    }

    @Override
    public List<AdjustmentAttempt> findByImportId(Long importId, int page, int size) {
        return repository.findByImportIdOrderByEntryIdAsc(importId, PageRequest.of(page, size)).stream()
                .map(mapper::toDomain)
                .toList();
    }

    @Override
    public long countByImportId(Long importId) {
        return repository.countByImportId(importId);
    }

    private static String truncate(String value) {
        if (value == null || value.length() <= MAX_FAILURE_CODE) {
            return value;
        }
        return value.substring(0, MAX_FAILURE_CODE);
    }
}
