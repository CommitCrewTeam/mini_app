package com.miniecommerce.debcred.adapter.outbound.persistence.strategy;

import java.util.List;

/**
 * One way of persisting a chunk of rows; the adapter picks one at runtime.
 */
public interface EntrySaveStrategy<P, DATA> {

    void save(P param, List<? extends DATA> data);
}
