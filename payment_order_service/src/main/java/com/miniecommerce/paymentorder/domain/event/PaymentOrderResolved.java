package com.miniecommerce.paymentorder.domain.event;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.PaymentStatus;

import java.util.List;

/**
 * Final payment result published from payment_order_service to order_service.
 *
 * <p>State fields follow the reply convention: the producer sends its own state under its own
 * prefix ({@code paymentOrderSagaState} is payment_order's status), never a bare {@code status}
 * and never another service's state. The order saga branches on this field only.
 */
public record PaymentOrderResolved(
        Long orderId,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "payment_order's own terminal state (SUCCEEDED or FAILED); the only field the order saga branches on.")
        PaymentStatus paymentOrderSagaState,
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

    public PaymentOrderResolved(
            Long orderId,
            PaymentStatus paymentOrderSagaState,
            String ledgerHoldId,
            String ledgerTxnId) {
        this(orderId, paymentOrderSagaState, ledgerHoldId, ledgerTxnId, List.of());
    }
}
