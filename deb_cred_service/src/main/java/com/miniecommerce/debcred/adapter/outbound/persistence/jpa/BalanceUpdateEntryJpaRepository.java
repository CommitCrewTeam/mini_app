package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.entity.BalanceUpdateEntryJpaEntity;

import java.util.Collection;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.repository.query.Param;

public interface BalanceUpdateEntryJpaRepository extends JpaRepository<BalanceUpdateEntryJpaEntity, Long> {

    List<BalanceUpdateEntryJpaEntity> findByImportIdOrderByIdAsc(Long importId, Pageable pageable);

    List<BalanceUpdateEntryJpaEntity> findByImportIdAndStatusInOrderByIdAsc(Long importId,
                                                                            Collection<String> statuses);

    long countByImportId(Long importId);

    long countByImportIdAndStatusIn(Long importId, Collection<String> statuses);

    @Query("""
            SELECT e.fakeKey FROM BalanceUpdateEntryJpaEntity e
            WHERE e.importId = :importId AND e.fakeKey IN :fakeKeys
            GROUP BY e.fakeKey HAVING COUNT(e) > 1
            """)
    List<String> findDuplicateFakeKeys(@Param("importId") Long importId,
                                       @Param("fakeKeys") Collection<String> fakeKeys);

    List<BalanceUpdateEntryJpaEntity> findByImportIdAndStatusInOrderByIdAsc(
            Long importId, Collection<String> statuses, Pageable pageable);

    /**
     * Bulk JPQL updates must explicitly check and increment the optimistic-lock version.
     */
    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE BalanceUpdateEntryJpaEntity e
            SET e.status = :status, e.matchVersion = :matchVersion, e.errorMessage = :errorMessage,
                e.version = e.version + 1, e.updatedAt = offset_datetime
            WHERE e.id = :id AND e.version = :version AND e.status IN (:expectedStatuses)
            """)
    int updateEntryIfVersionMatches(@Param("id") Long id, @Param("version") Long version,
                                    @Param("expectedStatuses") Collection<String> expectedStatuses,
                                    @Param("status") String status, @Param("matchVersion") Long matchVersion,
                                    @Param("errorMessage") String errorMessage);

    @Query("""
            SELECT e.status AS status, COUNT(e) AS cnt
            FROM BalanceUpdateEntryJpaEntity e
            WHERE e.importId = :importId
            GROUP BY e.status
            """)
    List<StatusCount> summarizeStatuses(@Param("importId") Long importId);

    @Query("""
            SELECT e.importId AS importId, e.status AS status, COUNT(e) AS cnt
            FROM BalanceUpdateEntryJpaEntity e
            WHERE e.importId IN :importIds
            GROUP BY e.importId, e.status
            """)
    List<ImportStatusCount> summarizeStatusesByImportIds(
            @Param("importIds") Collection<Long> importIds);

    interface StatusCount {
        String getStatus();

        long getCnt();
    }

    interface ImportStatusCount {
        Long getImportId();

        String getStatus();

        long getCnt();
    }
}
