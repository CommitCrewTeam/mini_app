package com.miniecommerce.order.adapter.inbound.rest;

import com.miniecommerce.order.domain.OrderFlowPojo.PaymentView;
import com.miniecommerce.order.app.service.OrderPaymentTrackingService;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/orders")
public class OrderPaymentController {
    private final OrderPaymentTrackingService service;

    public OrderPaymentController(OrderPaymentTrackingService service) {
        this.service = service;
    }

    @GetMapping("/{id}/payment")
    public Mono<PaymentView> findPaymentByOrderId(@PathVariable Long id) {
        return service.findPaymentByOrderId(id);
    }
}
