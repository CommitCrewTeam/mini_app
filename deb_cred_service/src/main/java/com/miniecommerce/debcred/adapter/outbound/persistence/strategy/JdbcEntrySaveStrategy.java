package com.miniecommerce.debcred.adapter.outbound.persistence.strategy;

import java.util.List;
import java.util.function.BiFunction;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Batch-inserts rows with plain JDBC; the domain supplies the SQL and the column binding.
 */
public final class JdbcEntrySaveStrategy<P, DATA> implements EntrySaveStrategy<P, DATA> {

    private final JdbcTemplate jdbcTemplate;
    private final String sql;
    private final BiFunction<P, DATA, Object[]> binder;

    public JdbcEntrySaveStrategy(JdbcTemplate jdbcTemplate, String sql, BiFunction<P, DATA, Object[]> binder) {
        this.jdbcTemplate = jdbcTemplate;
        this.sql = sql;
        this.binder = binder;
    }

    @Override
    public void save(P param, List<? extends DATA> data) {
        if (data.isEmpty()) {
            return;
        }
        jdbcTemplate.batchUpdate(sql, data.stream().map(row -> binder.apply(param, row)).toList());
    }
}
