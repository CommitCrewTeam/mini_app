package com.miniecommerce.paymentexecutor.domain;
import com.miniecommerce.common.payment.*;
public record PaymentRecord(PaymentCommand command, PaymentStatus status, String holdId, String ledgerTxnId) {
    public PaymentView view() { return new PaymentView(command.orderId(), status, holdId, ledgerTxnId); }
}
