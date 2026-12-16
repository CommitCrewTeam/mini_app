package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.LedgerHoldEntity;
import com.miniecommerce.auth.domain.LedgerPojo.HoldCheckRow;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LedgerHoldJpaRepository extends JpaRepository<LedgerHoldEntity, String> {

    /**
     * Creates the hold row when requested, locks the existing row, and evaluates payload/state
     * conflicts in a single statement.
     */
    @Query(value = """
            WITH inserted AS (
                INSERT INTO ledger_hold
                    (id, reference_id, account_id, settlement_account, amount, currency, status)
                SELECT :id, :referenceId, :accountId, :settlementAccount, :amount, :currency, 'HOLD_PENDING'
                WHERE :createIfAbsent
                ON CONFLICT DO NOTHING
                RETURNING id, reference_id, account_id, settlement_account, amount, currency, status
            ),
            existing AS (
                SELECT id, reference_id, account_id, settlement_account, amount, currency, status
                FROM ledger_hold
                WHERE id = :id AND NOT EXISTS (SELECT 1 FROM inserted)
                FOR UPDATE
            ),
            hold AS (
                SELECT * FROM inserted
                UNION ALL
                SELECT * FROM existing
            )
            SELECT
                hold.id AS "id",
                hold.reference_id AS "referenceId",
                hold.account_id AS "accountId",
                hold.settlement_account AS "settlementAccount",
                hold.amount AS "amount",
                hold.currency AS "currency",
                hold.status AS "status",
                CASE
                    WHEN hold.id <> :id THEN 'HOLD_NOT_FOUND'
                    WHEN hold.reference_id <> :referenceId
                      OR hold.account_id <> :accountId
                      OR hold.settlement_account <> :settlementAccount
                      OR hold.amount <> :amount
                      OR hold.currency <> :currency THEN 'HOLD_PAYLOAD_CONFLICT'
                    WHEN hold.status <> :expectedStatus THEN 'HOLD_STATE_CONFLICT'
                    ELSE NULL
                END AS "failureCode"
            FROM hold
            """, nativeQuery = true)
    Optional<HoldCheckRow> check(@Param("id") String id,
                                 @Param("referenceId") String referenceId,
                                 @Param("accountId") Long accountId,
                                 @Param("settlementAccount") Long settlementAccount,
                                 @Param("amount") long amount,
                                 @Param("currency") String currency,
                                 @Param("expectedStatus") String expectedStatus,
                                 @Param("createIfAbsent") boolean createIfAbsent);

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
