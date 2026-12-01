package com.miniecommerce.paymentexecutor.adapter.inbound.rest;
import com.miniecommerce.paymentexecutor.app.port.inbound.PaymentUseCase;
import com.miniecommerce.common.payment.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
@RestController
@RequestMapping("/internal/v1/payment-attempts")
public class PaymentController {
    private final PaymentUseCase service;
    public PaymentController(PaymentUseCase service) { this.service=service; }
    @PostMapping @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<PaymentView> accept(@Valid @RequestBody PaymentCommand command) { return service.accept(command); }
    @GetMapping("/{id}")
    public Mono<PaymentView> find(@PathVariable String id) { return service.find(id)
        .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND))); }
}
