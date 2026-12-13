package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.AccountBalanceEntity;
import com.miniecommerce.auth.app.port.outbound.persistence.AccountBalancePort;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceView;
import com.miniecommerce.auth.domain.LedgerPojo.BalanceSnapshot;

@Component
public class AccountBalancePersistenceAdapter implements AccountBalancePort {

    private final AccountBalanceJpaRepository repository;

    public AccountBalancePersistenceAdapter(AccountBalanceJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public Map<Long, BalanceSnapshot> findForUpdateByAccountIdIn(List<Long> accountIds) {
        return repository.findForUpdateByAccountIdIn(accountIds).stream()
                .collect(Collectors.toMap(
                        AccountBalanceEntity::getAccountId,
                        entity -> new BalanceSnapshot(
                                entity.getAccountId(),
                                entity.getCurrency(),
                                entity.getBalance(),
                                entity.getHeldAmount())));
    }

    @Override
    public List<AccountBalanceView> findViewsByAccountIdIn(List<Long> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return List.of();
        }
        return repository.findByAccountIdIn(accountIds).stream()
                .map(entity -> new AccountBalanceView(
                        entity.getAccountId(),
                        entity.getBalance(),
                        entity.getHeldAmount(),
                        entity.getCurrency() == null ? null : entity.getCurrency().trim(),
                        entity.getVersion(),
                        entity.getUpdatedAt()))
                .toList();
    }

    @Override
    public int holdAmount(Long accountId, long amount) {
        return repository.holdAmount(accountId, amount);
    }

    @Override
    public int postDebit(Long accountId, long balance, long amount) {
        return repository.postDebit(accountId, balance, amount);
    }

    @Override
    public int credit(Long accountId, long balance) {
        return repository.credit(accountId, balance);
    }

    @Override
    public int releaseAmount(Long accountId, long amount) {
        return repository.releaseAmount(accountId, amount);
    }

    @Override
    public int debit(Long accountId, long amount) {
        return repository.debit(accountId, amount);
    }

    @Override
    public int creditAmount(Long accountId, long amount) {
        return repository.creditAmount(accountId, amount);
    }
}
