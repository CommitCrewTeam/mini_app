package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.LedgerOperationEntity;
import com.miniecommerce.auth.app.port.outbound.persistence.LedgerOperationPort;

@Component
public class LedgerOperationPersistenceAdapter implements LedgerOperationPort {

    private final LedgerOperationJpaRepository repository;

    public LedgerOperationPersistenceAdapter(LedgerOperationJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public void record(String operationKey, String holdId, String messageId, String action, String status) {
        repository.save(LedgerOperationEntity.builder()
                .operationKey(operationKey)
                .holdId(holdId)
                .messageId(messageId)
                .action(action)
                .status(status)
                .build());
    }
}
