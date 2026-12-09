package com.miniecommerce.shipping.domain.event;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.miniecommerce.common.domain.SagaStepFail;
import java.util.List;

/** Reply sent to order_service after a create-shipment command is handled. */
public record ShipmentResult(
    Long orderId,
    Long shipmentId,
    String status,
    String trackingNumber,
    String shippingMethodCode,
    @JsonProperty("saga_step_fail") @JsonAlias("sagaStepFail") List<SagaStepFail> sagaStepFail) {

  public static final String CREATED = "CREATED";
  public static final String FAILED = "FAILED";

  public ShipmentResult {
    sagaStepFail = SagaStepFail.normalize(sagaStepFail);
  }

  public ShipmentResult(
      Long orderId, Long shipmentId, String status, String trackingNumber, String shippingMethodCode) {
    this(orderId, shipmentId, status, trackingNumber, shippingMethodCode, List.of());
  }
}
