package com.miniecommerce.order.domain.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import java.util.List;

import com.miniecommerce.common.domain.SagaStepFail;
/** Final payment result emitted by payment_order_service after the worker saga finishes. */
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


  public static final String SUCCEEDED = "SUCCEEDED";
  public static final String FAILED = "FAILED";

  public boolean paid() {
    return SUCCEEDED.equals(status);
  }
}
