package com.miniecommerce.order.app.port.outbound.messaging;

import com.miniecommerce.order.domain.OrderFlowPojo.PaymentCommand;
import reactor.core.publisher.Mono;

public interface PublishPaymentCommandPort {
    Mono<Void> publish(PaymentCommand command);
}
