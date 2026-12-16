package com.miniecommerce.auth.adapter.outbound.persistence.jpa;


import java.util.List;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.AccountBalanceEntity;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AdjustmentRow;
import com.miniecommerce.auth.domain.AccountPaymentPojo.BalanceChangeRow;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountBalanceJpaRepository extends JpaRepository<AccountBalanceEntity, Long> {

    List<AccountBalanceEntity> findByAccountIdIn(List<Long> accountIds);

    /**
     * Locks both rows in account_id order, validates the accounts and available funds, then charges
     * held_amount of the source account. Returns failure code and resulting balances.
     */
    @Query(value = """
            WITH target AS MATERIALIZED (
                SELECT account_id, btrim(currency) AS currency, balance, held_amount
                FROM account_balance
                WHERE account_id IN (:sourceAccount, :settlementAccount)
                ORDER BY account_id
                FOR UPDATE
            ),
            checked AS MATERIALIZED (
                SELECT CASE
                    WHEN NOT EXISTS (SELECT 1 FROM target WHERE account_id = :sourceAccount)
                      OR NOT EXISTS (SELECT 1 FROM target WHERE account_id = :settlementAccount)
                      OR EXISTS (SELECT 1 FROM target WHERE currency <> :currency)
                        THEN 'ACCOUNT_OR_CURRENCY_INVALID'
                    WHEN (SELECT balance - held_amount FROM target WHERE account_id = :sourceAccount) < :amount
                        THEN 'INSUFFICIENT_FUNDS'
                    ELSE NULL
                END AS failure_code
            ),
            updated AS (
                UPDATE account_balance ab
                SET held_amount = ab.held_amount + :amount,
                    version = ab.version + 1,
                    updated_at = CURRENT_TIMESTAMP
                WHERE ab.account_id = :sourceAccount
                  AND (SELECT failure_code FROM checked) IS NULL
                RETURNING ab.account_id, ab.balance
            )
            SELECT
                (SELECT failure_code FROM checked) AS "failureCode",
                (SELECT balance FROM updated WHERE account_id = :sourceAccount) AS "sourceBalance",
                (SELECT balance FROM target WHERE account_id = :settlementAccount) AS "settlementBalance"
            """, nativeQuery = true)
    BalanceChangeRow hold(@Param("sourceAccount") Long sourceAccount,
                          @Param("settlementAccount") Long settlementAccount,
                          @Param("amount") long amount,
                          @Param("currency") String currency);

    /**
     * Locks both rows in account_id order, validates and applies debit + credit in one statement.
     */
    @Query(value = """
            WITH target AS MATERIALIZED (
                SELECT account_id, btrim(currency) AS currency, balance, held_amount
                FROM account_balance
                WHERE account_id IN (:sourceAccount, :settlementAccount)
                ORDER BY account_id
                FOR UPDATE
            ),
            checked AS MATERIALIZED (
                SELECT CASE
                    WHEN NOT EXISTS (SELECT 1 FROM target WHERE account_id = :sourceAccount)
                      OR NOT EXISTS (SELECT 1 FROM target WHERE account_id = :settlementAccount)
                      OR EXISTS (SELECT 1 FROM target WHERE currency <> :currency)
                        THEN 'ACCOUNT_OR_CURRENCY_INVALID'
                    WHEN (SELECT held_amount FROM target WHERE account_id = :sourceAccount) < :amount
                        THEN 'HELD_BALANCE_MISMATCH'
                    WHEN (SELECT balance FROM target WHERE account_id = :settlementAccount)
                         > 9223372036854775807 - :amount
                        THEN 'BALANCE_OVERFLOW'
                    ELSE NULL
                END AS failure_code
            ),
            updated AS (
                UPDATE account_balance ab
                SET balance = CASE WHEN ab.account_id = :sourceAccount
                                   THEN ab.balance - :amount
                                   ELSE ab.balance + :amount END,
                    held_amount = CASE WHEN ab.account_id = :sourceAccount
                                       THEN ab.held_amount - :amount
                                       ELSE ab.held_amount END,
                    version = ab.version + 1,
                    updated_at = CURRENT_TIMESTAMP
                WHERE ab.account_id IN (:sourceAccount, :settlementAccount)
                  AND (SELECT failure_code FROM checked) IS NULL
                RETURNING ab.account_id, ab.balance
            )
            SELECT
                (SELECT failure_code FROM checked) AS "failureCode",
                (SELECT balance FROM updated WHERE account_id = :sourceAccount) AS "sourceBalance",
                (SELECT balance FROM updated WHERE account_id = :settlementAccount) AS "settlementBalance"
            """, nativeQuery = true)
    BalanceChangeRow post(@Param("sourceAccount") Long sourceAccount,
                          @Param("settlementAccount") Long settlementAccount,
                          @Param("amount") long amount,
                          @Param("currency") String currency);

    /**
     * Locks the accounts, validates source currency/held balance and releases held_amount in one
     * statement.
     */
    @Query(value = """
            WITH target AS MATERIALIZED (
                SELECT account_id, btrim(currency) AS currency, balance, held_amount
                FROM account_balance
                WHERE account_id IN (:sourceAccount, :settlementAccount)
                ORDER BY account_id
                FOR UPDATE
            ),
            checked AS MATERIALIZED (
                SELECT CASE
                    WHEN NOT EXISTS (SELECT 1 FROM target WHERE account_id = :sourceAccount)
                      OR EXISTS (
                          SELECT 1 FROM target
                          WHERE account_id = :sourceAccount AND currency <> :currency
                      ) THEN 'ACCOUNT_OR_CURRENCY_INVALID'
                    WHEN (SELECT held_amount FROM target WHERE account_id = :sourceAccount) < :amount
                        THEN 'HELD_BALANCE_MISMATCH'
                    ELSE NULL
                END AS failure_code
            ),
            updated AS (
                UPDATE account_balance ab
                SET held_amount = ab.held_amount - :amount,
                    version = ab.version + 1,
                    updated_at = CURRENT_TIMESTAMP
                WHERE ab.account_id = :sourceAccount
                  AND (SELECT failure_code FROM checked) IS NULL
                RETURNING ab.account_id, ab.balance
            )
            SELECT
                (SELECT failure_code FROM checked) AS "failureCode",
                (SELECT balance FROM updated WHERE account_id = :sourceAccount) AS "sourceBalance",
                (SELECT balance FROM target WHERE account_id = :settlementAccount) AS "settlementBalance"
            """, nativeQuery = true)
    BalanceChangeRow release(@Param("sourceAccount") Long sourceAccount,
                             @Param("settlementAccount") Long settlementAccount,
                             @Param("amount") long amount,
                             @Param("currency") String currency);

    /**
     * Direct debit/credit for the perf adjustment endpoint in one SQL statement.
     * The UPDATE returns the new balance and the outer SELECT explains a miss:
     * the account exists (INSUFFICIENT_FUNDS) or not (ACCOUNT_NOT_FOUND).
     */
    @Query(value = """
            WITH updated AS (
                UPDATE account_balance
                SET balance = balance + CASE WHEN :direction = 'CREDIT' THEN :amount ELSE -:amount END,
                    version = version + 1,
                    updated_at = CURRENT_TIMESTAMP
                WHERE account_id = :accountId
                  AND (:direction = 'CREDIT' OR balance - held_amount >= :amount)
                RETURNING balance
            )
            SELECT
                CASE
                    WHEN EXISTS (SELECT 1 FROM updated) THEN NULL
                    WHEN EXISTS (SELECT 1 FROM account_balance WHERE account_id = :accountId)
                        THEN 'INSUFFICIENT_FUNDS'
                    ELSE 'ACCOUNT_NOT_FOUND'
                END AS "failureCode",
                (SELECT balance FROM updated) AS "balanceAfter"
            """, nativeQuery = true)
    AdjustmentRow adjust(@Param("accountId") Long accountId,
                         @Param("direction") String direction,
                         @Param("amount") long amount);
}
