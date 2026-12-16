package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.LedgerOperationEntity;
import com.miniecommerce.auth.app.port.outbound.persistence.LedgerOperationPort;
import com.miniecommerce.auth.domain.LedgerPojo.LedgerOperation;

@Component
public class LedgerOperationPersistenceAdapter implements LedgerOperationPort {

    private final LedgerOperationJpaRepository repository;

    public LedgerOperationPersistenceAdapter(LedgerOperationJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public void record(LedgerOperation operation) {
        repository.save(LedgerOperationEntity.builder()
                .operationKey(operation.operationKey())
                .holdId(operation.holdId())
                .messageId(operation.messageId())
                .action(operation.action().name())
                .status(operation.status().name())
                .build());
    }
}
