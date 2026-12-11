package com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa.entity.BalanceUpdateEntryJpaEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface BalanceUpdateEntryJpaRepository
        extends JpaRepository<BalanceUpdateEntryJpaEntity, Long> {

    @Query(value = """
            SELECT * FROM balance_update_entry
            WHERE status = 'QUEUED'
            ORDER BY id
            LIMIT :limit
            """, nativeQuery = true)
    List<BalanceUpdateEntryJpaEntity> findQueued(@Param("limit") int limit);

    @Modifying
    @Transactional
    @Query(value = """
            UPDATE balance_update_entry
            SET status = :status,
                error_message = :errorMessage,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = :entryId AND status = 'QUEUED'
            """, nativeQuery = true)
    int markOutcome(@Param("entryId") Long entryId,
            @Param("status") String status,
            @Param("errorMessage") String errorMessage);
}
