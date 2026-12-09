package com.miniecommerce.order.app.service;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.OrderStatus;
import com.miniecommerce.order.domain.event.ShipmentResult;
import java.util.List;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** Applies the shipping_service reply to the order state machine. */
@Service
public class OrderShipmentTrackingService {

  private static final int ERROR_LIMIT = 1000;

  private final OrderPersistencePort orders;

  public OrderShipmentTrackingService(OrderPersistencePort orders) {
    this.orders = orders;
  }

  /**
   * A created shipment moves a paid order from CONFIRMED to SHIPPING. A failed shipment keeps the
   * order where it is and records the reason on the order row.
   */
  @FlowStep(flow = "place_order", id = "order.apply_shipment_result")
  public Mono<Void> applyShipmentResult(ShipmentResult result) {
    if (result.created()) {
      return orders
          .updateStatusIfIn(result.orderId(), OrderStatus.SHIPPED, List.of(OrderStatus.PAYMENT_PROCESSED))
          .then();
    }
    return orders
        .updateStatusAndErrorIfIn(
            result.orderId(),
            OrderStatus.PAYMENT_PROCESSED,
            limit("Shipment failed: " + result.status()),
            List.of(OrderStatus.PAYMENT_PROCESSED))
        .then();
  }

  private static String limit(String error) {
    if (error == null || error.isBlank()) {
      return "Shipment failed";
    }
    return error.length() <= ERROR_LIMIT ? error : error.substring(0, ERROR_LIMIT);
  }
}
