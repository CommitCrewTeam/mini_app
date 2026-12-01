package com.miniecommerce.ledger.adapter.inbound.rest;

import com.miniecommerce.common.payment.*;
import com.miniecommerce.ledger.app.service.LedgerService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/internal/v1/ledger/holds")
public class LedgerController {
    private final LedgerService service;
    public LedgerController(LedgerService service) { this.service = service; }

    @PostMapping
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<LedgerReply> hold(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody PaymentCommand command) {
        return service.hold(key, command);
    }
    @PostMapping("/{id}/post")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<LedgerReply> post(@PathVariable String id, @RequestHeader("Idempotency-Key") String key) {
        return service.finish(id, key, "POST");
    }
    @PostMapping("/{id}/release")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<LedgerReply> release(@PathVariable String id, @RequestHeader("Idempotency-Key") String key) {
        return service.finish(id, key, "RELEASE");
    }
    @GetMapping("/{id}")
    public Mono<LedgerReply> find(@PathVariable String id) { return service.find(id); }
}
