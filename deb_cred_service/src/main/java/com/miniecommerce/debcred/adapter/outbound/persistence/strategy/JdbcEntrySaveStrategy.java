package com.miniecommerce.debcred.adapter.outbound.persistence.strategy;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * Delegates to a batch insert; the domain supplies the SQL and parameter binding.
 */
public final class JdbcEntrySaveStrategy<P, DATA> implements EntrySaveStrategy<P, DATA> {

    private final BiConsumer<P, List<? extends DATA>> insert;

    public JdbcEntrySaveStrategy(BiConsumer<P, List<? extends DATA>> insert) {
        this.insert = insert;
    }

    @Override
    public void save(P param, List<? extends DATA> data) {
        insert.accept(param, data);
    }
}
