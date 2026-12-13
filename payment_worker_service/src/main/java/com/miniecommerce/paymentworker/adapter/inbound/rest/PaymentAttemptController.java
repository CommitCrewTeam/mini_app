package com.miniecommerce.paymentworker.adapter.inbound.rest;

import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import com.miniecommerce.paymentworker.app.port.inbound.PaymentWorkerUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/internal/v1/payment-attempts")
public class PaymentAttemptController {
    private final PaymentWorkerUseCase service;

    public PaymentAttemptController(PaymentWorkerUseCase service) {
        this.service = service;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<PaymentView> createPaymentAttempt(@Valid @RequestBody PaymentCommand command) {
        return service.createPaymentAttempt(command);
    }

    @GetMapping("/{id}")
    public Mono<PaymentView> findByOrderId(@PathVariable String id) {
        return service
                .findByOrderId(id)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }
}
