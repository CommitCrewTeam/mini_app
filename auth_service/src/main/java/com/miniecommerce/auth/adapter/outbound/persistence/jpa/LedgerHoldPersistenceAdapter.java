package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.app.port.outbound.persistence.LedgerHoldPort;
import com.miniecommerce.auth.domain.LedgerPojo.HoldSnapshot;

@Component
public class LedgerHoldPersistenceAdapter implements LedgerHoldPort {

    private final LedgerHoldJpaRepository repository;

    public LedgerHoldPersistenceAdapter(LedgerHoldJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public int insertIfAbsent(
            String id,
            String referenceId,
            Long accountId,
            Long settlementAccount,
            long amount,
            String currency) {
        return repository.insertIfAbsent(id, referenceId, accountId, settlementAccount, amount, currency);
    }

    @Override
    public Optional<HoldSnapshot> findForUpdate(String id) {
        return repository.findByIdForUpdate(id)
                .map(entity -> new HoldSnapshot(
                        entity.getId(),
                        entity.getReferenceId(),
                        entity.getAccountId(),
                        entity.getSettlementAccount(),
                        entity.getAmount(),
                        entity.getCurrency(),
                        entity.getStatus()));
    }

    @Override
    public int updateStatus(String id, String status, UUID ledgerTxnId) {
        return repository.updateStatus(id, status, ledgerTxnId);
    }

    @Override
    public int reject(String id, String status, String failureCode) {
        return repository.reject(id, status, failureCode);
    }
}
