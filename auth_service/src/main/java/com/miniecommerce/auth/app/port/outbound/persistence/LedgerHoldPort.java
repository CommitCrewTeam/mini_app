package com.miniecommerce.auth.app.port.outbound.persistence;

import com.miniecommerce.auth.domain.LedgerPojo.HoldCheck;
import com.miniecommerce.auth.domain.LedgerPojo.HoldCheckResult;
import com.miniecommerce.auth.domain.LedgerPojo.HoldRejection;
import com.miniecommerce.auth.domain.LedgerPojo.HoldStatusChange;

public interface LedgerHoldPort {
    /**
     * Inserts a new HOLD_PENDING hold for HOLD commands, locks the hold row and validates its
     * payload/state in one SQL statement.
     */
    HoldCheckResult check(HoldCheck check);

    int updateStatus(HoldStatusChange change);

    int reject(HoldRejection rejection);
}
