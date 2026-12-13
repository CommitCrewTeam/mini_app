package com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa.entity.BalanceUpdateEntryJpaEntity;
import com.miniecommerce.debcredworker.app.port.outbound.BalanceUpdateEntryPort;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

import java.util.List;

import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateEntryRepositoryAdapter implements BalanceUpdateEntryPort {

    private final BalanceUpdateEntryJpaRepository repository;

    public BalanceUpdateEntryRepositoryAdapter(BalanceUpdateEntryJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<BalanceUpdateCommand> pollQueued(int limit) {
        return repository.findQueued(limit).stream()
                .map(BalanceUpdateEntryRepositoryAdapter::toCommand)
                .toList();
    }

    @Override
    public void markOutcome(Long entryId, String status, String failureCode) {
        repository.markOutcome(entryId, status, failureCode);
    }

    private static BalanceUpdateCommand toCommand(BalanceUpdateEntryJpaEntity entity) {
        return new BalanceUpdateCommand(entity.importId + ":" + entity.id, entity.importId, entity.id,
                entity.accountId, entity.direction, entity.amount, entity.currency, 1);
    }
}
