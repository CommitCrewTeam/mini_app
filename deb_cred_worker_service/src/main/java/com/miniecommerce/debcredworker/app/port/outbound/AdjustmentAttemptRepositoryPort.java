package com.miniecommerce.debcredworker.app.port.outbound;

import com.miniecommerce.debcredworker.domain.AdjustmentAttempt;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

import java.util.List;
import java.util.Optional;

public interface AdjustmentAttemptRepositoryPort {

    /**
     * Inserts a PENDING attempt for the entry if none exists; returns false on redelivery.
     */
    boolean claim(BalanceUpdateCommand command);

    Optional<AdjustmentAttempt> findById(Long entryId);

    void markApplied(Long entryId, Long balanceAfter);

    void markRejected(Long entryId, String failureCode);

    void markFailed(Long entryId, String failureCode);

    List<AdjustmentAttempt> findByImportId(Long importId, int page, int size);

    long countByImportId(Long importId);
}
