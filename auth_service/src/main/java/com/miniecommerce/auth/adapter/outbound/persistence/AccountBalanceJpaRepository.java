package com.miniecommerce.auth.adapter.outbound.persistence;

import java.util.List;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountBalanceJpaRepository extends JpaRepository<AccountBalanceEntity, UUID> {

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("SELECT b FROM AccountBalanceEntity b WHERE b.accountId IN :ids ORDER BY b.accountId")
  List<AccountBalanceEntity> findForUpdateByAccountIdIn(@Param("ids") List<UUID> ids);

  @Modifying
  @Query(value = """
      UPDATE account_balance
      SET held_amount = held_amount + :amount, version = version + 1, updated_at = CURRENT_TIMESTAMP
      WHERE account_id = :accountId
      """, nativeQuery = true)
  int holdAmount(@Param("accountId") UUID accountId, @Param("amount") long amount);

  @Modifying
  @Query(value = """
      UPDATE account_balance
      SET balance = :balance, held_amount = held_amount - :amount, version = version + 1, updated_at = CURRENT_TIMESTAMP
      WHERE account_id = :accountId
      """, nativeQuery = true)
  int postDebit(@Param("accountId") UUID accountId, @Param("balance") long balance, @Param("amount") long amount);

  @Modifying
  @Query(value = """
      UPDATE account_balance
      SET balance = :balance, version = version + 1, updated_at = CURRENT_TIMESTAMP
      WHERE account_id = :accountId
      """, nativeQuery = true)
  int credit(@Param("accountId") UUID accountId, @Param("balance") long balance);

  @Modifying
  @Query(value = """
      UPDATE account_balance
      SET held_amount = held_amount - :amount, version = version + 1, updated_at = CURRENT_TIMESTAMP
      WHERE account_id = :accountId
      """, nativeQuery = true)
  int releaseAmount(@Param("accountId") UUID accountId, @Param("amount") long amount);
}
