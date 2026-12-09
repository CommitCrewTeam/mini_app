package com.miniecommerce.paymentorder.domain.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import java.util.List;

import com.miniecommerce.common.domain.SagaStepFail;
/** Final payment result published from payment_order_service to order_service. */
public record OrderPaymentResult(
    Long orderId,
    String status,
    String sagaState,
    String ledgerHoldId,
    String ledgerTxnId,
    long sagaVersion,
    @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
  public OrderPaymentResult { sagaStepFail = SagaStepFail.normalize(sagaStepFail); }
  public OrderPaymentResult(
    Long orderId,
    String status,
    String sagaState,
    String ledgerHoldId,
    String ledgerTxnId,
    long sagaVersion) {
    this(orderId, status, sagaState, ledgerHoldId, ledgerTxnId, sagaVersion, List.of());
  }
}
