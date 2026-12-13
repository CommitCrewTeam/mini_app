package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.LedgerTransactionEntity;
import com.miniecommerce.auth.app.port.outbound.persistence.LedgerTransactionPort;

@Component
public class LedgerTransactionPersistenceAdapter implements LedgerTransactionPort {

    private final LedgerTransactionJpaRepository repository;

    public LedgerTransactionPersistenceAdapter(LedgerTransactionJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public void recordEntry(
            UUID transactionId,
            Long accountId,
            String direction,
            long amount,
            String currency,
            long balanceAfter,
            String type,
            String idempotencyKey,
            String referenceId) {
        repository.save(LedgerTransactionEntity.builder()
                .transactionId(transactionId)
                .accountId(accountId)
                .direction(direction)
                .amount(amount)
                .currency(currency)
                .balanceAfter(balanceAfter)
                .type(type)
                .idempotencyKey(idempotencyKey)
                .referenceId(referenceId)
                .build());
    }
}
