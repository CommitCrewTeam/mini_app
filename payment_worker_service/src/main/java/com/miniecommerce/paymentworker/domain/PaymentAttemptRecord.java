package com.miniecommerce.paymentworker.domain;

import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;

public record PaymentAttemptRecord(
    PaymentCommand command, PaymentStatus status, String holdId, String ledgerTxnId, long version) {
  public PaymentAttemptRecord(PaymentCommand command, PaymentStatus status, String holdId, String ledgerTxnId) {
    this(command, status, holdId, ledgerTxnId, 0);
  }
  public PaymentView toPaymentView() {
    return new PaymentView(command.orderId(), status, holdId, ledgerTxnId);
  }
}
