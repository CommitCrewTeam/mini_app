package com.miniecommerce.paymentworker.domain.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.paymentworker.domain.PaymentWorkerSagaState;

import java.util.List;

/**
 * Versioned fact emitted by the payment saga, not a command to move money.
 *
 * <p>State fields follow the reply convention: the worker sends its own state under its own
 * prefix ({@code paymentWorkerSagaState}), never a bare {@code status}; payment_order maps it
 * into its own status vocabulary.
 */
public record PaymentWorkerExecuted(
        String paymentOrderId,
        @KeyTakeWay(type = KeyTakeWayType.CONCURRENCY,
                message = "Transition number of the worker saga. The consumer applies it only when its stored number is lower, so a stale or replayed reply cannot overwrite a newer state.")
        long paymentWorkerSagaVersion,
        @KeyTakeWay(type = KeyTakeWayType.READABILITY,
                message = "Worker saga step after this transition; the only state field on the wire. payment_order maps it into its own status vocabulary.")
        PaymentWorkerSagaState paymentWorkerSagaState,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "Hold id from the transaction service; null until the hold exists, non-null from AUTHORIZING onward.")
        String ledgerHoldId,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "Ledger posting id from the transaction service; null until posting succeeds.")
        String ledgerTxnId,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
    public PaymentWorkerExecuted {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public PaymentWorkerExecuted(
            String paymentOrderId,
            long paymentWorkerSagaVersion,
            PaymentWorkerSagaState paymentWorkerSagaState,
            String ledgerHoldId,
            String ledgerTxnId) {
        this(paymentOrderId, paymentWorkerSagaVersion, paymentWorkerSagaState, ledgerHoldId, ledgerTxnId, List.of());
    }
}
