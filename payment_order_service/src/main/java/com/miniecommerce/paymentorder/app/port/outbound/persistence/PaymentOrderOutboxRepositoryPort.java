package com.miniecommerce.paymentorder.app.port.outbound.persistence;

import com.miniecommerce.common.messaging.outbox.OutboxRelayPort;
import com.miniecommerce.paymentorder.domain.PaymentOrderOutboxMessage;
import reactor.core.publisher.Mono;

public interface PaymentOrderOutboxRepositoryPort extends OutboxRelayPort {
    Mono<Void> append(PaymentOrderOutboxMessage message);
}
