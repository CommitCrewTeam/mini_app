package com.miniecommerce.auth.adapter.outbound.persistence.jpa;

import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.miniecommerce.auth.app.port.outbound.persistence.LedgerTransactionPort;
import com.miniecommerce.auth.domain.LedgerPojo.LedgerTransactionEntry;

@Component
public class LedgerTransactionPersistenceAdapter implements LedgerTransactionPort {

    private static final String INSERT_SQL = """
            INSERT INTO ledger_transaction
                (transaction_id, account_id, direction, amount, currency,
                 balance_after, type, idempotency_key, reference_id)
            VALUES %s
            """;
    private static final String ROW_PLACEHOLDERS = "(?, ?, ?, ?, ?, ?, ?, ?, ?)";

    private final JdbcTemplate jdbcTemplate;

    public LedgerTransactionPersistenceAdapter(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void recordEntries(List<LedgerTransactionEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            return;
        }
        String placeholders = String.join(
                ", ", Collections.nCopies(entries.size(), ROW_PLACEHOLDERS));
        Object[] parameters = entries.stream()
                .flatMap(entry -> Stream.of(
                        entry.transactionId(),
                        entry.accountId(),
                        entry.direction().name(),
                        entry.amount(),
                        entry.currency(),
                        entry.balanceAfter(),
                        entry.type().name(),
                        entry.idempotencyKey(),
                        entry.referenceId()))
                .toArray();
        jdbcTemplate.update(INSERT_SQL.formatted(placeholders), parameters);
    }
}
