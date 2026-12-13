package com.miniecommerce.auth.adapter.outbound.persistence.jpa;


import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.LedgerHoldEntity;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerHoldJpaRepository extends JpaRepository<LedgerHoldEntity, String> {

    @Modifying
    @Query(value = """
            INSERT INTO ledger_hold (id, reference_id, account_id, settlement_account, amount, currency, status)
            VALUES (:id, :referenceId, :accountId, :settlementAccount, :amount, :currency, 'HOLD_PENDING')
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("id") String id,
                       @Param("referenceId") String referenceId,
                       @Param("accountId") Long accountId,
                       @Param("settlementAccount") Long settlementAccount,
                       @Param("amount") long amount,
                       @Param("currency") String currency);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT h FROM LedgerHoldEntity h WHERE h.id = :id")
    Optional<LedgerHoldEntity> findByIdForUpdate(@Param("id") String id);

    @Modifying
    @Query(value = """
            UPDATE ledger_hold
            SET status = :status, ledger_txn_id = :ledgerTxnId, updated_at = CURRENT_TIMESTAMP
            WHERE id = :id
            """, nativeQuery = true)
    int updateStatus(@Param("id") String id,
                     @Param("status") String status,
                     @Param("ledgerTxnId") UUID ledgerTxnId);

    @Modifying
    @Query(value = """
            UPDATE ledger_hold
            SET status = :status, failure_code = :failureCode, updated_at = CURRENT_TIMESTAMP
            WHERE id = :id
            """, nativeQuery = true)
    int reject(@Param("id") String id,
               @Param("status") String status,
               @Param("failureCode") String failureCode);
}
