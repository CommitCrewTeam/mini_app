package com.miniecommerce.auth.adapter.outbound.persistence.jpa;


import java.util.List;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.AccountBalanceEntity;
import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountBalanceJpaRepository extends JpaRepository<AccountBalanceEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT b FROM AccountBalanceEntity b WHERE b.accountId IN :ids ORDER BY b.accountId")
    List<AccountBalanceEntity> findForUpdateByAccountIdIn(@Param("ids") List<Long> ids);

    List<AccountBalanceEntity> findByAccountIdIn(List<Long> accountIds);

    /**
     * Direct debit for the perf adjustment endpoint; 0 when missing or insufficient.
     */
    @Modifying
    @Query(value = """
            UPDATE account_balance
            SET balance = balance - :amount, version = version + 1, updated_at = CURRENT_TIMESTAMP
            WHERE account_id = :accountId AND balance - held_amount >= :amount
            """, nativeQuery = true)
    int debit(@Param("accountId") Long accountId, @Param("amount") long amount);

    /**
     * Direct credit for the perf adjustment endpoint; 0 when the account is missing.
     */
    @Modifying
    @Query(value = """
            UPDATE account_balance
            SET balance = balance + :amount, version = version + 1, updated_at = CURRENT_TIMESTAMP
            WHERE account_id = :accountId
            """, nativeQuery = true)
    int creditAmount(@Param("accountId") Long accountId, @Param("amount") long amount);

    @Modifying
    @Query(value = """
            UPDATE account_balance
            SET held_amount = held_amount + :amount, version = version + 1, updated_at = CURRENT_TIMESTAMP
            WHERE account_id = :accountId
            """, nativeQuery = true)
    int holdAmount(@Param("accountId") Long accountId, @Param("amount") long amount);

    @Modifying
    @Query(value = """
            UPDATE account_balance
            SET balance = :balance, held_amount = held_amount - :amount, version = version + 1, updated_at = CURRENT_TIMESTAMP
            WHERE account_id = :accountId
            """, nativeQuery = true)
    int postDebit(@Param("accountId") Long accountId, @Param("balance") long balance, @Param("amount") long amount);

    @Modifying
    @Query(value = """
            UPDATE account_balance
            SET balance = :balance, version = version + 1, updated_at = CURRENT_TIMESTAMP
            WHERE account_id = :accountId
            """, nativeQuery = true)
    int credit(@Param("accountId") Long accountId, @Param("balance") long balance);

    @Modifying
    @Query(value = """
            UPDATE account_balance
            SET held_amount = held_amount - :amount, version = version + 1, updated_at = CURRENT_TIMESTAMP
            WHERE account_id = :accountId
            """, nativeQuery = true)
    int releaseAmount(@Param("accountId") Long accountId, @Param("amount") long amount);
}
