package com.miniecommerce.ledger.domain;

import com.miniecommerce.common.payment.LedgerReply;
import java.util.UUID;

public record LedgerHold(String id, String reference, UUID source, UUID settlement, long amount,
        String currency, String status, UUID transactionId) {
    public LedgerReply reply() {
        return new LedgerReply(id, status, transactionId == null ? null : transactionId.toString());
    }
}
