package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.app.port.outbound.persistence.AccountInboxPort;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountInboxClaim;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountInboxEntry;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountInboxClaimRow;

@Component
public class AccountInboxPersistenceAdapter implements AccountInboxPort {

    private final AccountInboxJpaRepository repository;

    public AccountInboxPersistenceAdapter(AccountInboxJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public AccountInboxClaim claim(AccountInboxEntry entry) {
        AccountInboxClaimRow row = repository.claim(
                entry.messageId(), entry.operationKey(), entry.fingerprint());
        boolean inserted = Boolean.TRUE.equals(row.getInserted());
        if (!inserted && (row.getVisibleCount() == null || row.getVisibleCount() == 0)) {
            // A concurrent command committed after this statement's snapshot: read again with a fresh snapshot.
            row = repository.readClaimState(
                    entry.messageId(), entry.operationKey(), entry.fingerprint());
        }
        return new AccountInboxClaim(
                Boolean.TRUE.equals(row.getInserted()),
                Boolean.TRUE.equals(row.getConflict()),
                row.getResponse());
    }

    @Override
    public int updateResponse(String operationKey, String response) {
        return repository.updateResponse(operationKey, response);
    }
}
