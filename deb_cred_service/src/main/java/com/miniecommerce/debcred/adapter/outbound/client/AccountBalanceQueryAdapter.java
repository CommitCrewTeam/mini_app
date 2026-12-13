package com.miniecommerce.debcred.adapter.outbound.client;

import com.miniecommerce.debcred.adapter.outbound.client.dto.AccountBalanceViewDto;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;

import java.util.Collection;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

@Component
public class AccountBalanceQueryAdapter implements AccountBalanceQueryPort {

    private final AccountBalanceClient client;

    public AccountBalanceQueryAdapter(AccountBalanceClient client) {
        this.client = client;
    }

    @Override
    public Map<Long, AccountBalanceSnapshot> findByAccountIds(Collection<Long> accountIds) {
        if (accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        String ids = accountIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        var views = client.getBalances(ids);
        if (views == null || views.isEmpty()) {
            return Map.of();
        }
        return views.stream()
                .map(AccountBalanceQueryAdapter::toSnapshot)
                .collect(Collectors.toMap(AccountBalanceSnapshot::accountId, Function.identity()));
    }

    private static AccountBalanceSnapshot toSnapshot(AccountBalanceViewDto view) {
        return new AccountBalanceSnapshot(view.accountId(), view.balance(), view.heldAmount(),
                view.currency() == null ? null : view.currency().trim(), view.version(), view.updatedAt());
    }
}
