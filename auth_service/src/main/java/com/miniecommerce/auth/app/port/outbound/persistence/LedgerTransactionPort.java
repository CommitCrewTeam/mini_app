package com.miniecommerce.auth.app.port.outbound.persistence;

import java.util.List;

import com.miniecommerce.auth.domain.LedgerPojo.LedgerTransactionEntry;

public interface LedgerTransactionPort {
    /**
     * Inserts all journal entries with one multi-row INSERT statement.
     */
    void recordEntries(List<LedgerTransactionEntry> entries);
}
