package com.miniecommerce.paymentorder.adapter.inbound.rest;

import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.app.port.inbound.PaymentOrderUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/internal/v1/payment-orders")
public class PaymentOrderController {
    private final PaymentOrderUseCase service;

    public PaymentOrderController(PaymentOrderUseCase service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<PaymentView> createPaymentOrder(@Valid @RequestBody PaymentCommand command) {
        return service.createPaymentOrder(command);
    }

    @GetMapping("/{id}")
    public Mono<PaymentView> findByOrderId(@PathVariable Long id) {
        return service
                .findByOrderId(id)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }
}
