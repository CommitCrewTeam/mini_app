package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.List;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.app.port.outbound.persistence.AccountBalancePort;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceAdjustmentResult;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceView;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AdjustmentRow;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceChangeRow;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceAdjustment;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceChangeResult;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceHold;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceRelease;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceTransfer;
import com.miniecommerce.auth.domain.enums.AccountFailureCode;

@Component
public class AccountBalancePersistenceAdapter implements AccountBalancePort {

    private final AccountBalanceJpaRepository repository;

    public AccountBalancePersistenceAdapter(AccountBalanceJpaRepository repository) {
        this.repository = repository;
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
    public BalanceChangeResult hold(BalanceHold hold) {
        return toBalanceChange(repository.hold(
                hold.sourceAccount(), hold.settlementAccount(), hold.amount(), hold.currency()));
    }

    @Override
    public BalanceChangeResult post(BalanceTransfer transfer) {
        return toBalanceChange(repository.post(
                transfer.sourceAccount(), transfer.settlementAccount(),
                transfer.amount(), transfer.currency()));
    }

    @Override
    public BalanceChangeResult release(BalanceRelease release) {
        return toBalanceChange(repository.release(
                release.sourceAccount(), release.settlementAccount(),
                release.amount(), release.currency()));
    }

    @Override
    public AccountBalanceAdjustmentResult adjust(BalanceAdjustment adjustment) {
        AdjustmentRow row = repository.adjust(
                adjustment.accountId(), adjustment.direction().name(), adjustment.amount());
        String failure = row.getFailureCode();
        AccountFailureCode failureCode = failure == null ? null : AccountFailureCode.valueOf(failure);
        return new AccountBalanceAdjustmentResult(failureCode, row.getBalanceAfter());
    }

    private static BalanceChangeResult toBalanceChange(BalanceChangeRow row) {
        String failure = row.getFailureCode();
        AccountFailureCode failureCode = failure == null ? null : AccountFailureCode.valueOf(failure);
        return new BalanceChangeResult(
                failureCode, row.getSourceBalance(), row.getSettlementBalance());
    }
}
