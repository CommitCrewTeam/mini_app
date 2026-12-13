package com.miniecommerce.shipping.domain.event;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.domain.SagaStepFail;

import java.util.List;

/**
 * Reply sent to order_service after a create-shipment command is handled.
 *
 * <p>State fields follow the reply convention: the producer sends its own state under its own
 * prefix ({@code shippingSagaState}), never a bare {@code status}.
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
}
