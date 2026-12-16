package com.miniecommerce.debcred.app.port.outbound;

import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import java.util.List;

public interface BalanceUpdateOutboxPort {
    /** Must join the transaction that moves the entries to QUEUED. */
    void enqueue(List<BalanceUpdateEntry> entries);
}
