package com.miniecommerce.transaction.adapter.inbound.rest;

import com.miniecommerce.transaction.domain.PaymentTransactionPojo.*;
import com.miniecommerce.transaction.app.port.inbound.PaymentTransactionUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/internal/v1/transactions")
public class PaymentTransactionController {
    private final PaymentTransactionUseCase service;

    public PaymentTransactionController(PaymentTransactionUseCase service) {
        this.service = service;
    }

    @PostMapping
    public Mono<PaymentView> createTransaction(@Valid @RequestBody PaymentCommand command) {
        return service.createTransaction(command);
    }

    @PostMapping("/{id}/post")
    public Mono<PaymentView> requestPosting(@PathVariable String id) {
        return service.requestPosting(id);
    }

    @PostMapping("/{id}/release")
    public Mono<PaymentView> requestRelease(@PathVariable String id) {
        return service.requestRelease(id);
    }

    @GetMapping("/{id}")
    public Mono<PaymentView> findByOrderId(@PathVariable String id) {
        return service
                .findByOrderId(id)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND)));
    }
}
