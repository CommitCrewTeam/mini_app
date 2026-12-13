package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.entity.BalanceUpdateImportJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BalanceUpdateImportJpaRepository
        extends JpaRepository<BalanceUpdateImportJpaEntity, Long>,
        JpaSpecificationExecutor<BalanceUpdateImportJpaEntity> {

    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE BalanceUpdateImportJpaEntity i
            SET i.status = 'APPROVE_IN_PROGRESS', i.version = i.version + 1, i.updatedAt = offset_datetime
            WHERE i.id = :id AND i.version = :version AND i.status = 'VALIDATE_SUCCEEDED'
            """)
    int claimImportForApproval(@Param("id") Long id, @Param("version") Long version);

    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE BalanceUpdateImportJpaEntity i
            SET i.status = 'VALIDATE_IN_PROGRESS', i.version = i.version + 1, i.updatedAt = offset_datetime
            WHERE i.id = :id
              AND i.status IN ('VALIDATE_SUCCEEDED', 'VALIDATE_FAILED', 'APPROVE_VALIDATION_FAILED')
            """)
    int claimImportForValidation(@Param("id") Long id);

    @Modifying(clearAutomatically = true)
    @Query("""
            UPDATE BalanceUpdateImportJpaEntity i
            SET i.status = 'VALIDATE_FAILED', i.error = :error,
                i.version = i.version + 1, i.updatedAt = offset_datetime
            WHERE i.id = :id AND i.status = 'VALIDATE_IN_PROGRESS'
            """)
    int markValidationFailedIfInProgress(@Param("id") Long id, @Param("error") String error);
}
