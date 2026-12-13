package com.miniecommerce.debcred.adapter.outbound.persistence.jdbc;

import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateEntryJdbcRepository {

    private static final String INSERT_IMPORTED_ENTRY = """
            INSERT INTO balance_update_entry
                (import_id, row_number, account_id, direction, amount, currency,
                 fake_key, match_version, status, error_message)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private final JdbcTemplate jdbcTemplate;

    public BalanceUpdateEntryJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public int insertImportedEntries(Long importId, List<? extends BalanceUpdateEntry> entries) {
        if (entries.isEmpty()) {
            return 0;
        }
        return jdbcTemplate.batchUpdate(INSERT_IMPORTED_ENTRY, entries.stream()
                .map(entry -> new Object[]{
                        importId,
                        entry.getRowNumber(),
                        entry.getAccountId(),
                        entry.getDirection() == null ? null : entry.getDirection().name(),
                        entry.getAmount(),
                        entry.getCurrency(),
                        entry.getFakeKey(),
                        entry.getMatchVersion(),
                        entry.getStatus() == BalanceUpdateEntryStatus.INVALID ? "INVALID" : "PENDING_VALIDATION",
                        entry.getErrorMessage()})
                .toList()).length;
    }
}
