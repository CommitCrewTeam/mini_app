package com.miniecommerce.paymentorder.app.port.outbound;
import com.miniecommerce.common.payment.*;
import reactor.core.publisher.Mono;
public interface ExecutorPort {
 Mono<PaymentView> submit(PaymentCommand command);
 Mono<PaymentView> find(String id);
}
