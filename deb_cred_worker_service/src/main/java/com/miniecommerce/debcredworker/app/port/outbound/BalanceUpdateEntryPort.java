package com.miniecommerce.debcredworker.app.port.outbound;

import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

import java.util.List;

/**
 * Access to the coordinator's entries in the shared database.
 */
public interface BalanceUpdateEntryPort {

    /**
     * Case 1 (poll): next QUEUED entries, oldest first.
     */
    List<BalanceUpdateCommand> pollQueued(int limit);

    /**
     * Moves a QUEUED entry to APPLIED or REJECTED. The status guard makes it safe under concurrent
     * polling and Kafka redelivery; 0 rows means someone else already settled the entry.
     */
    void markOutcome(Long entryId, String status, String failureCode);
}
