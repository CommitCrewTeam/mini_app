package com.miniecommerce.debcredworker.app.port.outbound;

import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentOutcome;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

public interface AccountAdjustmentPort {

    /**
     * Applies the debit/credit to the authoritative account. {@code operationKey} makes the call
     * idempotent at auth_service even if a previous attempt timed out after applying.
     */
    AdjustmentOutcome adjust(BalanceUpdateCommand command, String operationKey);
}
