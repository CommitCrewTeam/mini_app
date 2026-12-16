package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.Optional;

import org.springframework.stereotype.Component;

import com.miniecommerce.auth.app.port.outbound.persistence.LedgerHoldPort;
import com.miniecommerce.auth.domain.LedgerPojo.HoldCheck;
import com.miniecommerce.auth.domain.LedgerPojo.HoldCheckResult;
import com.miniecommerce.auth.domain.LedgerPojo.HoldRejection;
import com.miniecommerce.auth.domain.LedgerPojo.HoldStatusChange;
import com.miniecommerce.auth.domain.LedgerPojo.HoldCheckRow;
import com.miniecommerce.auth.domain.LedgerPojo.HoldSnapshot;
import com.miniecommerce.auth.domain.enums.AccountFailureCode;
import com.miniecommerce.auth.domain.enums.HoldStatus;

@Component
public class LedgerHoldPersistenceAdapter implements LedgerHoldPort {

    private final LedgerHoldJpaRepository repository;

    public LedgerHoldPersistenceAdapter(LedgerHoldJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    public HoldCheckResult check(HoldCheck check) {
        Optional<HoldCheckRow> row = repository.check(
                check.holdId(), check.referenceId(), check.accountId(), check.settlementAccount(),
                check.amount(), check.currency(), check.expectedStatus().name(), check.createIfAbsent());
        if (row.isEmpty() && check.createIfAbsent()) {
            // A concurrent transaction created the hold after this statement's snapshot: lock it with a fresh read.
            row = repository.check(
                    check.holdId(), check.referenceId(), check.accountId(), check.settlementAccount(),
                    check.amount(), check.currency(), check.expectedStatus().name(), false);
        }
        return row.map(LedgerHoldPersistenceAdapter::toResult)
                .orElseGet(() -> HoldCheckResult.rejected(AccountFailureCode.HOLD_NOT_FOUND));
    }

    private static HoldCheckResult toResult(HoldCheckRow row) {
        HoldSnapshot hold = new HoldSnapshot(
                row.getId(),
                row.getReferenceId(),
                row.getAccountId(),
                row.getSettlementAccount(),
                row.getAmount(),
                row.getCurrency(),
                HoldStatus.from(row.getStatus()));
        String failure = row.getFailureCode();
        return new HoldCheckResult(
                failure == null ? null : AccountFailureCode.valueOf(failure), hold);
    }

    @Override
    public int updateStatus(HoldStatusChange change) {
        return repository.updateStatus(change.holdId(), change.status().name(), change.ledgerTxnId());
    }

    @Override
    public int reject(HoldRejection rejection) {
        return repository.reject(rejection.holdId(), rejection.status().name(), rejection.failureCode().name());
    }
}
