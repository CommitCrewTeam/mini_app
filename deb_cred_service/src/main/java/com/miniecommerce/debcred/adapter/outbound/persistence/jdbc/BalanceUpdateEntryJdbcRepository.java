package com.miniecommerce.debcred.adapter.outbound.persistence.jdbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import com.miniecommerce.debcred.domain.enums.Direction;

import java.time.OffsetDateTime;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BalanceUpdateEntryJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    public BalanceUpdateEntryJdbcRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /**
     * Moves the approvable entries of one validated page to QUEUED and returns exactly the rows
     * the statement changed. The UPDATE itself locks the matched rows, so the status check and the
     * write cannot be interleaved with another writer, and the returned count tells the caller
     * whether the page still matched what approval validated.
     */
    @KeyTakeWay(types = {KeyTakeWayType.ATOMIC_UPDATE},
            message = "The queue transition lives in one UPDATE ... RETURNING: no entity is loaded, mutated in memory, or re-saved per row.")
    public List<BalanceUpdateEntry> markPageQueued(Long importId, long firstEntryId, long lastEntryId) {
        return jdbcTemplate.query("""
                UPDATE balance_update_entry
                SET status = ?, version = version + 1, updated_at = CURRENT_TIMESTAMP
                WHERE import_id = ? AND id BETWEEN ? AND ? AND status IN (?, ?)
                RETURNING id, version, import_id, row_number, account_id, direction, amount, currency,
                          fake_key, match_version, status, error_message, created_at, updated_at
                """, (rs, rowNumber) -> new BalanceUpdateEntry(
                        rs.getLong("id"),
                        rs.getLong("version"),
                        rs.getLong("import_id"),
                        rs.getLong("row_number"),
                        rs.getObject("account_id", Long.class),
                        rs.getString("direction") == null ? null : Direction.valueOf(rs.getString("direction")),
                        rs.getObject("amount", Long.class),
                        rs.getString("currency"),
                        rs.getString("fake_key"),
                        rs.getObject("match_version", Long.class),
                        BalanceUpdateEntryStatus.valueOf(rs.getString("status")),
                        rs.getString("error_message"),
                        rs.getObject("created_at", OffsetDateTime.class),
                        rs.getObject("updated_at", OffsetDateTime.class)),
                BalanceUpdateEntryStatus.QUEUED.name(),
                importId, firstEntryId, lastEntryId,
                BalanceUpdateEntryStatus.VALID.name(), BalanceUpdateEntryStatus.WARNING.name());

    }
}
