package com.miniecommerce.paymentorder.adapter.inbound.rest;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.paymentorder.app.port.inbound.PaymentMethodUseCase;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

import java.util.List;

@RestController
public class PaymentMethodController {
    private final PaymentMethodUseCase methods;

    public PaymentMethodController(PaymentMethodUseCase methods) {
        this.methods = methods;
    }

    @GetMapping("/api/v1/payment-methods")
    @FlowStep(flow = "preview_order", id = "payment_order.active_methods")
    public Mono<ApiResponse<List<Method>>> active() {
        return methods.findActive()
                .map(method -> new Method(method.id(), method.code(), method.name(), method.active()))
                .collectList().map(ApiResponse::success);
    }

    public record Method(Long id,
            String code,
            String name,
            boolean active) {
    }
}
