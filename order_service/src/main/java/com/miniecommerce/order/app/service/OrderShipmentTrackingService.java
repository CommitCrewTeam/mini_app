package com.miniecommerce.order.app.service;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.OrderStatus;
import com.miniecommerce.order.domain.event.ShipmentResolved;

import java.util.List;

import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Applies the shipping_service reply to the order state machine.
 */
@Service
public class OrderShipmentTrackingService {

    private final OrderPersistencePort orders;

    public OrderShipmentTrackingService(OrderPersistencePort orders) {
        this.orders = orders;
    }

    /**
     * A created shipment moves a paid order from PAYMENT_PROCESSED to SHIPPED. A failed shipment keeps
     * the order at PAYMENT_PROCESSED and records the reason on the order row. Shipping's own state is
     * always copied to the orders.shipping_saga_state column.
     */
    @FlowStep(flow = "place_order", id = "order.apply_shipment_result")
    public Mono<Void> applyShipmentResult(ShipmentResolved result) {
        List<OrderStatus> from = List.of(OrderStatus.PAYMENT_PROCESSED);
        return switch (result.shippingSagaState()) {
            case ShipmentResolved.CREATED -> orders
                    .updateShipmentResultIfIn(result.orderId(), OrderStatus.SHIPPED, null,
                            result.shippingSagaState(), from)
                    .then();
            case ShipmentResolved.FAILED -> orders
                    .updateShipmentResultIfIn(result.orderId(), OrderStatus.PAYMENT_PROCESSED, "Shipment failed",
                            result.shippingSagaState(), from)
                    .then();
            default ->
                    Mono.error(new IllegalArgumentException("Unknown shipment result state: " + result.shippingSagaState()));
        };
    }
}
