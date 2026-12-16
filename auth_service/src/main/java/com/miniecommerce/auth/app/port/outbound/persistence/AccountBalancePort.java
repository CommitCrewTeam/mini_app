package com.miniecommerce.auth.app.port.outbound.persistence;

import java.util.List;

import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceAdjustmentResult;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceView;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceAdjustment;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceChangeResult;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceHold;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceRelease;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceTransfer;

public interface AccountBalancePort {
    /**
     * Non-locking read used by the internal balance query endpoint.
     */
    List<AccountBalanceView> findViewsByAccountIdIn(List<Long> accountIds);

    /**
     * Locks both accounts, validates currency/funds, charges held_amount and returns balances in one
     * SQL statement.
     */
    BalanceChangeResult hold(BalanceHold hold);

    /**
     * Locks both accounts, validates currency/held balance/overflow and moves the amount from source
     * to settlement in one SQL statement.
     */
    BalanceChangeResult post(BalanceTransfer transfer);

    /**
     * Locks the accounts, validates source currency/held balance and releases held_amount in one SQL
     * statement.
     */
    BalanceChangeResult release(BalanceRelease release);

    /**
     * Direct debit/credit for the perf adjustment endpoint in one SQL statement.
     * Returns the new balance on success, otherwise the failure code (ACCOUNT_NOT_FOUND or
     * INSUFFICIENT_FUNDS for DEBIT).
     */
    AccountBalanceAdjustmentResult adjust(BalanceAdjustment adjustment);
}
