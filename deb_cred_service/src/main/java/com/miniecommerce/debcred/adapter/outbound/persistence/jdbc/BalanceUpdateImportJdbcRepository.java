package com.miniecommerce.debcred.adapter.outbound.persistence.jdbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateImportJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    public BalanceUpdateImportJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "VALIDATE_SUCCEEDED -> APPROVE_IN_PROGRESS claims approval; the status and version predicates prevent concurrent approval or validation from taking the same import.")
    public int claimImportForApproval(Long id, Long version) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import
                SET status = 'APPROVE_IN_PROGRESS', version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND version = ? AND status = 'VALIDATE_SUCCEEDED'
                """, id, version);
    }

    public int finishValidation(Long id) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import i
                SET status = CASE
                        WHEN EXISTS (
                            SELECT 1
                            FROM balance_update_entry e
                            WHERE e.import_id = i.id
                            GROUP BY e.import_id
                            HAVING COUNT(*) = SUM(CASE WHEN e.status IN ('VALID', 'WARNING') THEN 1 ELSE 0 END)
                        ) THEN 'VALIDATE_SUCCEEDED'
                        ELSE 'VALIDATE_FAILED'
                    END,
                    error = NULL,
                    version = version + 1,
                    updated_at = CURRENT_TIMESTAMP
                WHERE i.id = ? AND i.status IN ('UPLOAD_IN_PROGRESS', 'VALIDATE_IN_PROGRESS')
                """, id);
    }

    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "VALIDATE_IN_PROGRESS reserves the import for validation; only retryable completed states can enter, excluding validation or approval already in progress.")
    public int claimImportForValidation(Long id) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import
                SET status = 'VALIDATE_IN_PROGRESS', version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                  AND status IN ('VALIDATE_SUCCEEDED', 'VALIDATE_FAILED', 'APPROVE_VALIDATION_FAILED')
                """, id);
    }

    public int markUploadFailed(Long id, String error) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import
                SET status = 'UPLOAD_FAILED', error = ?,
                    version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'UPLOAD_IN_PROGRESS'
                """, error, id);
    }

    public int markValidationFailedIfInProgress(Long id, String error) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import
                SET status = 'VALIDATE_FAILED', error = ?,
                    version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'VALIDATE_IN_PROGRESS'
                """, error, id);
    }
}
