package com.miniecommerce.paymentworker.app.port.outbound.persistence;

import com.miniecommerce.common.messaging.outbox.OutboxRelayPort;
import com.miniecommerce.paymentworker.domain.PaymentWorkerOutboxMessage;
import reactor.core.publisher.Mono;

public interface PaymentWorkerOutboxRepositoryPort extends OutboxRelayPort {
    Mono<Void> append(PaymentWorkerOutboxMessage message);
}
