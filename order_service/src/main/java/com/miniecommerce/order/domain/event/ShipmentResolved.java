package com.miniecommerce.order.domain.event;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.domain.SagaStepFail;

import java.util.List;

/**
 * Reply from shipping_service for the create-shipment command.
 *
 * <p>{@code shippingSagaState} is shipping's own state; it is stored as-is in the
 * {@code orders.shipping_saga_state} column, so the order row always distinguishes its own
 * {@code status} from the state reported by the shipping hop.
 */
public record ShipmentResolved(
        Long orderId,
        Long shipmentId,
        @KeyTakeWay(type = KeyTakeWayType.DOMAIN,
                message = "shipping's own terminal state (CREATED or FAILED); the only field the order saga branches on.")
        String shippingSagaState,
        String trackingNumber,
        String shippingMethodCode,
        @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {

    public static final String CREATED = "CREATED";
    public static final String FAILED = "FAILED";

    public ShipmentResolved {
        sagaStepFail = SagaStepFail.normalize(sagaStepFail);
    }

    public ShipmentResolved(
            Long orderId, Long shipmentId, String shippingSagaState, String trackingNumber, String shippingMethodCode) {
        this(orderId, shipmentId, shippingSagaState, trackingNumber, shippingMethodCode, List.of());
    }

    public boolean created() {
        return CREATED.equals(shippingSagaState);
    }
}
