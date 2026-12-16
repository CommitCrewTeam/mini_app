package com.miniecommerce.auth.app.port.outbound.persistence;

import com.miniecommerce.auth.domain.LedgerPojo.LedgerOperation;

public interface LedgerOperationPort {
    void record(LedgerOperation operation);
}
