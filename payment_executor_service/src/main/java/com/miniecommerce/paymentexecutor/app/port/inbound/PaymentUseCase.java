package com.miniecommerce.paymentexecutor.app.port.inbound;
import com.miniecommerce.common.payment.*;
import reactor.core.publisher.Mono;
public interface PaymentUseCase {
    Mono<PaymentView> accept(PaymentCommand command);
    Mono<PaymentView> find(String id);
}
