package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.AccountInboxEntity;
import com.miniecommerce.auth.app.port.outbound.persistence.AccountInboxPort;

@Component
public class AccountInboxPersistenceAdapter implements AccountInboxPort {

    private final AccountInboxJpaRepository repository;

    public AccountInboxPersistenceAdapter(AccountInboxJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public int insertIfAbsent(String messageId, String operationKey, String fingerprint) {
        return repository.insertIfAbsent(messageId, operationKey, fingerprint);
    }

    @Override
    public List<String> findFingerprints(String messageId, String operationKey) {
        return repository.findFingerprints(messageId, operationKey);
    }

    @Override
    public Optional<String> findResponse(String operationKey) {
        return repository.findByOperationKey(operationKey).map(AccountInboxEntity::getResponse);
    }

    @Override
    public int updateResponse(String operationKey, String response) {
        return repository.updateResponse(operationKey, response);
    }
}
