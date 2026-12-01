package com.miniecommerce.order.adapter.inbound.rest;
import com.miniecommerce.common.payment.PaymentView;
import com.miniecommerce.order.app.service.OrderPaymentService;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
@RestController
@RequestMapping("/api/v1/orders")
public class OrderPaymentController {
    private final OrderPaymentService service;
    public OrderPaymentController(OrderPaymentService service) {this.service=service;}
    @GetMapping("/{id}/payment")
    public Mono<PaymentView> find(@PathVariable String id) {return service.find(id);}
}
