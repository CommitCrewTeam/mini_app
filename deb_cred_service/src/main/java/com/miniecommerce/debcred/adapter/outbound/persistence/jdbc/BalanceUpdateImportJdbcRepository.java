package com.miniecommerce.debcred.adapter.outbound.persistence.jdbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalOutcome;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateImportJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    public BalanceUpdateImportJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "A completed validation -> APPROVE_IN_PROGRESS claims batch approval; the status and version predicates prevent concurrent approval or validation from taking the same import.")
    public int claimImportForApproval(Long id, Long version) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import
                SET status = 'APPROVE_IN_PROGRESS', error = NULL, version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND version = ? AND status IN ('VALIDATE_SUCCEEDED', 'VALIDATE_FAILED')
                """, id, version);
    }

    public void recordApprovalError(Long id, String error) {
        jdbcTemplate.update("""
                UPDATE balance_update_import
                SET error = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = ?
                """, error, id, BalanceUpdateImportStatus.APPROVE_IN_PROGRESS.name());
    }

    @KeyTakeWay(types = {KeyTakeWayType.ATOMIC_UPDATE},
            message = "One statement counts the entries, decides the final status and writes it, so the header is never loaded, saved back, or decided on a stale count.")
    public Optional<BalanceUpdateApprovalOutcome> finishApproval(Long id) {
        return jdbcTemplate.query("""
                WITH counts AS (
                    SELECT COUNT(*) AS total,
                           COALESCE(SUM(CASE WHEN status = 'INVALID' THEN 1 ELSE 0 END), 0) AS invalid,
                           COALESCE(SUM(CASE WHEN status = 'WARNING' THEN 1 ELSE 0 END), 0) AS warnings,
                           COALESCE(SUM(CASE WHEN status = 'PENDING_VALIDATION' THEN 1 ELSE 0 END), 0) AS pending,
                           COALESCE(SUM(CASE WHEN status IN ('QUEUED', 'APPLIED', 'REJECTED') THEN 1 ELSE 0 END), 0) AS processed
                    FROM balance_update_entry
                    WHERE import_id = ?
                )
                UPDATE balance_update_import i
                SET status = CASE
                        WHEN c.total > 0 AND c.processed = c.total AND i.error IS NULL THEN 'APPROVE_SUCCEEDED'
                        WHEN c.processed = 0 AND c.invalid = 0 AND c.pending = 0 AND c.total > 0 THEN 'VALIDATE_SUCCEEDED'
                        WHEN c.processed = 0 AND i.error IS NULL THEN 'APPROVE_VALIDATION_FAILED'
                        ELSE 'APPROVE_FAILED'
                    END,
                    error = CASE
                        WHEN c.total > 0 AND c.processed = c.total AND i.error IS NULL THEN NULL
                        ELSE c.processed || ' entries queued or processed; ' || c.invalid || ' invalid; '
                             || c.warnings || ' warnings; ' || c.pending || ' pending'
                             || COALESCE('; ' || i.error, '')
                    END,
                    version = i.version + 1,
                    updated_at = CURRENT_TIMESTAMP
                FROM counts c
                WHERE i.id = ? AND i.status = ?
                RETURNING i.status, i.error, c.invalid, c.warnings, c.pending, c.processed
                """, rs -> rs.next()
                        ? Optional.of(new BalanceUpdateApprovalOutcome(
                                BalanceUpdateImportStatus.valueOf(rs.getString("status")),
                                rs.getString("error"),
                                rs.getLong("invalid"),
                                rs.getLong("warnings"),
                                rs.getLong("pending"),
                                rs.getLong("processed")))
                        : Optional.empty(),
                id, id, BalanceUpdateImportStatus.APPROVE_IN_PROGRESS.name());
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
