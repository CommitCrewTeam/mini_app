package com.miniecommerce.order.domain.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.domain.SagaStepFail;

import java.util.List;

/**
 * Final payment result emitted by payment_order_service after the worker saga finishes.
 *
 * <p>{@code paymentOrderSagaState} is payment_order's own state; it is stored as-is in the
 * {@code orders.payment_order_saga_state} column, so the order row always distinguishes its own
 * {@code status} from the state reported by the payment hop. The producer's state is treated as
 * an opaque string here; deep payment detail stays in payment_order_service.
 */
public record PaymentOrderResolved(
        Long orderId,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "payment_order's own terminal state (SUCCEEDED or FAILED); the only field the order saga branches on.")
        String paymentOrderSagaState,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "Hold id from the transaction service; null when the payment never reached a hold.")
        String ledgerHoldId,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "Ledger posting id; null when the payment was reversed or failed.")
        String ledgerTxnId,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {
    public PaymentOrderResolved {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public static final String SUCCEEDED = "SUCCEEDED";
    public static final String FAILED = "FAILED";

    public boolean paid() {
        return SUCCEEDED.equals(paymentOrderSagaState);
    }
}
