package com.miniecommerce.paymentworker.domain.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import java.util.List;

import com.miniecommerce.common.domain.SagaStepFail;
/** Versioned fact emitted by the payment saga, not a command to move money. */
public record PaymentStatusChanged(
    String paymentOrderId,
    long sagaVersion,
    String sagaState,
    String status,
    String ledgerHoldId,
    String ledgerTxnId,
    @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
  public PaymentStatusChanged { sagaStepFail = SagaStepFail.normalize(sagaStepFail); }
  public PaymentStatusChanged(
    String paymentOrderId,
    long sagaVersion,
    String sagaState,
    String status,
    String ledgerHoldId,
    String ledgerTxnId) {
    this(paymentOrderId, sagaVersion, sagaState, status, ledgerHoldId, ledgerTxnId, List.of());
  }
}
