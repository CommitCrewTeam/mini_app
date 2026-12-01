package com.miniecommerce.paymentexecutor.app.port.outbound;
import com.miniecommerce.common.payment.*;
import reactor.core.publisher.Mono;
public interface PartnerPort {
    Mono<PaymentStatus> execute(PaymentCommand command);
    Mono<PaymentStatus> find(String orderId);
}
