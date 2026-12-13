package com.miniecommerce.paymentorder.domain.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.PaymentStatus;

import java.util.List;

/**
 * Versioned fact emitted by the payment saga, not a command to move money.
 *
 * <p>The worker's state is the only state field on the wire. payment_order maps it into its own
 * status vocabulary via {@link #paymentOrderStatus()}, so the {@code status} column of the
 * payment_order row only ever holds payment_order's own states.
 */
public record PaymentWorkerExecuted(
        Long paymentOrderId,
        @KeyTakeWay(type = KeyTakeWayType.CONCURRENCY,
                message = "Transition number of the worker saga. Replies with a number lower than the stored one are ignored, so a stale or replayed reply cannot overwrite a newer state.")
        long paymentWorkerSagaVersion,
        @KeyTakeWay(type = KeyTakeWayType.READABILITY,
                message = "Worker saga step after this transition, as emitted by the worker. Mapped into payment_order's own status and stored for tracing.")
        String paymentWorkerSagaState,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "Hold id from the transaction service; null until the hold exists.")
        String ledgerHoldId,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "Ledger posting id from the transaction service; null until posting succeeds.")
        String ledgerTxnId,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
    public PaymentWorkerExecuted {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public PaymentWorkerExecuted(
            Long paymentOrderId,
            long paymentWorkerSagaVersion,
            String paymentWorkerSagaState,
            String ledgerHoldId,
            String ledgerTxnId) {
        this(paymentOrderId, paymentWorkerSagaVersion, paymentWorkerSagaState, ledgerHoldId, ledgerTxnId, List.of());
    }

    /**
     * payment_order's own state derived from the worker's reply: terminal states map to
     * SUCCEEDED/FAILED, every in-flight step maps to PROCESSING. This is the only place the
     * worker's wire vocabulary is interpreted.
     */
    public PaymentStatus paymentOrderStatus() {
        return switch (paymentWorkerSagaState) {
            case "SUCCEEDED" -> PaymentStatus.SUCCEEDED;
            case "REVERSED", "FAILED" -> PaymentStatus.FAILED;
            case "HOLDING", "AUTHORIZING", "AUTHORIZED", "CAPTURING", "CAPTURED", "POSTING", "REVERSING" ->
                    PaymentStatus.PROCESSING;
            default -> throw new IllegalArgumentException("Unknown worker saga state: " + paymentWorkerSagaState);
        };
    }
}
