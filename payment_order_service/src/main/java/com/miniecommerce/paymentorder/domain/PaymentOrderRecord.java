package com.miniecommerce.paymentorder.domain;

import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;

public record PaymentOrderRecord(
    PaymentCommand command, PaymentStatus status, String holdId, String ledgerTxnId, long sagaVersion, String sagaState) {
  public PaymentOrderRecord(PaymentCommand command, PaymentStatus status, String holdId, String ledgerTxnId) {
    this(command, status, holdId, ledgerTxnId, 0, null);
  }
  public PaymentView toPaymentView() {
    return new PaymentView(command.orderId(), status, holdId, ledgerTxnId, sagaVersion, sagaState);
  }
}
