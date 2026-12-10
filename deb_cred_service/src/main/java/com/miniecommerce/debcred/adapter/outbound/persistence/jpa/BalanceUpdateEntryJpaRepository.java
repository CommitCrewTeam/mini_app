package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.entity.BalanceUpdateEntryJpaEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BalanceUpdateEntryJpaRepository extends JpaRepository<BalanceUpdateEntryJpaEntity, Long> {

    List<BalanceUpdateEntryJpaEntity> findByImportIdOrderByIdAsc(Long importId, Pageable pageable);

    List<BalanceUpdateEntryJpaEntity> findByImportIdAndStatusInOrderByIdAsc(Long importId,
            Collection<String> statuses);

    long countByImportId(Long importId);

    @Query("""
            SELECT e.status AS status, COUNT(e) AS cnt
            FROM BalanceUpdateEntryJpaEntity e
            WHERE e.importId = :importId
            GROUP BY e.status
            """)
    List<StatusCount> summarizeStatuses(@Param("importId") Long importId);

    interface StatusCount {
        String getStatus();

        long getCnt();
    }
}
