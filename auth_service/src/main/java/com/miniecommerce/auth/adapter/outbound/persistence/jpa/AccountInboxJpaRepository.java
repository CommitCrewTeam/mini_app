package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.AccountInboxEntity;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountInboxClaimRow;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountInboxJpaRepository extends JpaRepository<AccountInboxEntity, String> {

    /**
     * Atomically claims the inbox row and reads any already committed state for the same
     * message/operation. The adapter retries the read only when a concurrent transaction committed
     * after this statement's snapshot.
     */
    @Query(value = """
            WITH inserted AS (
                INSERT INTO account_inbox (message_id, operation_key, fingerprint)
                VALUES (:messageId, :operationKey, :fingerprint)
                ON CONFLICT DO NOTHING
                RETURNING 1
            ),
            visible AS (
                SELECT fingerprint, operation_key, response
                FROM account_inbox
                WHERE message_id = :messageId OR operation_key = :operationKey
            )
            SELECT
                EXISTS (SELECT 1 FROM inserted) AS "inserted",
                (SELECT count(*) FROM visible) AS "visibleCount",
                CASE
                    WHEN EXISTS (SELECT 1 FROM inserted) THEN false
                    ELSE COALESCE((SELECT bool_or(fingerprint <> :fingerprint) FROM visible), true)
                END AS "conflict",
                (SELECT response FROM visible WHERE operation_key = :operationKey LIMIT 1) AS "response"
            """, nativeQuery = true)
    AccountInboxClaimRow claim(@Param("messageId") String messageId,
                               @Param("operationKey") String operationKey,
                               @Param("fingerprint") String fingerprint);

    @Query(value = """
            SELECT
                false AS "inserted",
                count(*) AS "visibleCount",
                COALESCE(bool_or(fingerprint <> :fingerprint), true) AS "conflict",
                (SELECT response FROM account_inbox WHERE operation_key = :operationKey LIMIT 1) AS "response"
            FROM account_inbox
            WHERE message_id = :messageId OR operation_key = :operationKey
            """, nativeQuery = true)
    AccountInboxClaimRow readClaimState(@Param("messageId") String messageId,
                                        @Param("operationKey") String operationKey,
                                        @Param("fingerprint") String fingerprint);

    @Modifying
    @Query(value = """
            UPDATE account_inbox SET response = :response WHERE operation_key = :operationKey
            """, nativeQuery = true)
    int updateResponse(@Param("operationKey") String operationKey, @Param("response") String response);
}
