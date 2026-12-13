package com.miniecommerce.paymentorder.domain;

import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;

public record PaymentOrderRecord(
        PaymentCommand command,
        PaymentStatus status,
        String holdId,
        String ledgerTxnId,
        long paymentWorkerSagaVersion,
        String paymentWorkerSagaState) {
}
