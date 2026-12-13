package com.miniecommerce.paymentworker.adapter.inbound.rest;

import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.paymentworker.adapter.inbound.rest.dto.PartnerCallbackRequest;
import com.miniecommerce.paymentworker.app.port.inbound.PaymentWorkerUseCase;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

/**
 * Webhook exposed by the worker. The simulated partner calls it after its 1 second delay; the
 * endpoint only records the fact and lets the polling saga continue.
 */
@RestController
@RequestMapping("/internal/v1/payment-attempts")
public class PaymentPartnerCallbackController {
    private final PaymentWorkerUseCase service;

    public PaymentPartnerCallbackController(PaymentWorkerUseCase service) {
        this.service = service;
    }

    @PostMapping("/{orderId}/partner-callback")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @FlowStep(
            flow = "place_order",
            id = "payment_worker.partner_webhook",
            next = {
                    @FlowNext(step = "payment_worker.process", via = FlowTransport.LOCAL,
                            when = "Apply the partner result to the saga")
            })
    public Mono<Void> partnerCallback(
            @PathVariable String orderId, @Valid @RequestBody PartnerCallbackRequest request) {
        if (!orderId.equals(request.orderId())) {
            return Mono.error(new ResponseStatusException(HttpStatus.BAD_REQUEST, "orderId mismatch"));
        }
        return service.applyPartnerCallback(orderId, request.operation(), request.result());
    }
}
