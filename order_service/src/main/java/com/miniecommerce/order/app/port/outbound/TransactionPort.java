package com.miniecommerce.order.app.port.outbound;
import com.miniecommerce.common.payment.*;
import reactor.core.publisher.Mono;
public interface TransactionPort {
    Mono<PaymentView> submit(PaymentCommand command);
    Mono<PaymentView> find(String orderId);
}
