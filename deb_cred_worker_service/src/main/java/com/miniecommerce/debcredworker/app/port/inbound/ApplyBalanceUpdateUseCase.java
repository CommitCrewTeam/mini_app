package com.miniecommerce.debcredworker.app.port.inbound;

import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentAttemptPage;
import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentAttemptView;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

public interface ApplyBalanceUpdateUseCase {

    /**
     * Idempotently applies one execute command. Terminal outcomes are persisted; transient failures
     * are rethrown so Kafka redelivery retries the command.
     */
    void apply(BalanceUpdateCommand command);

    AdjustmentAttemptView get(Long entryId);

    AdjustmentAttemptPage listByImport(Long importId, int page, int size);
}
