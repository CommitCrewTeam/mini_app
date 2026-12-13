package com.miniecommerce.debcred.adapter.outbound.persistence.jdbc;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateImportJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    public BalanceUpdateImportJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int claimImportForApproval(Long id, Long version) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import
                SET status = 'APPROVE_IN_PROGRESS', version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND version = ? AND status = 'VALIDATE_SUCCEEDED'
                """, id, version);
    }

    public int finishValidationIfVersionMatches(Long id, Long version, String status, String error) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import
                SET status = ?, error = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND version = ? AND status = 'VALIDATE_IN_PROGRESS'
                """, status, error, id, version);
    }

    public int claimImportForValidation(Long id) {
        return jdbcTemplate.update("""
                UPDATE balance_update_import
                SET status = 'VALIDATE_IN_PROGRESS', version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE id = ?
                  AND status IN ('VALIDATE_SUCCEEDED', 'VALIDATE_FAILED', 'APPROVE_VALIDATION_FAILED')
                """, id);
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
