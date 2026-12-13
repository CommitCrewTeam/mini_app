package com.miniecommerce.auth.app.port.outbound.persistence;

import java.util.List;
import java.util.Map;

import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceView;
import com.miniecommerce.auth.domain.LedgerPojo.BalanceSnapshot;

public interface AccountBalancePort {
    Map<Long, BalanceSnapshot> findForUpdateByAccountIdIn(List<Long> accountIds);

    /**
     * Non-locking read used by the internal balance query endpoint.
     */
    List<AccountBalanceView> findViewsByAccountIdIn(List<Long> accountIds);

    int holdAmount(Long accountId, long amount);

    int postDebit(Long accountId, long balance, long amount);

    int credit(Long accountId, long balance);

    int releaseAmount(Long accountId, long amount);

    /**
     * Direct debit for the perf adjustment endpoint; 0 when missing or insufficient.
     */
    int debit(Long accountId, long amount);

    /**
     * Direct credit for the perf adjustment endpoint; 0 when the account is missing.
     */
    int creditAmount(Long accountId, long amount);
}
