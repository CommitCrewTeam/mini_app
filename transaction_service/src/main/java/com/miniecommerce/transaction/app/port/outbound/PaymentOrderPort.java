package com.miniecommerce.transaction.app.port.outbound;
import com.miniecommerce.common.payment.*;
import reactor.core.publisher.Mono;
public interface PaymentOrderPort {
 Mono<PaymentView> submit(PaymentCommand command);
 Mono<PaymentView> find(String id);
}
