package com.miniecommerce.paymentworker.domain;

import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;

public record PaymentAttemptRecord(
        PaymentCommand command,
        PaymentStatus status,
        String holdId,
        String ledgerTxnId,
        long version) {
}
