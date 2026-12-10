package com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa.entity.AdjustmentAttemptJpaEntity;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AdjustmentAttemptJpaRepository
        extends JpaRepository<AdjustmentAttemptJpaEntity, Long> {

    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO balance_update_attempt
                (entry_id, message_id, import_id, account_id, direction, amount, currency, status)
            VALUES
                (:entryId, :messageId, :importId, :accountId, :direction, :amount, :currency, 'PENDING')
            ON CONFLICT (entry_id) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("entryId") Long entryId,
            @Param("messageId") String messageId,
            @Param("importId") Long importId,
            @Param("accountId") Long accountId,
            @Param("direction") String direction,
            @Param("amount") long amount,
            @Param("currency") String currency);

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE balance_update_attempt
            SET status = :status,
                failure_code = :failureCode,
                balance_after = :balanceAfter,
                version = version + 1,
                updated_at = CURRENT_TIMESTAMP
            WHERE entry_id = :entryId
            """, nativeQuery = true)
    int updateOutcome(@Param("entryId") Long entryId,
            @Param("status") String status,
            @Param("failureCode") String failureCode,
            @Param("balanceAfter") Long balanceAfter);

    List<AdjustmentAttemptJpaEntity> findByImportIdOrderByEntryIdAsc(Long importId, Pageable pageable);

    long countByImportId(Long importId);
}
