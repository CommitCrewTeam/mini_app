package com.miniecommerce.paymentorder.app.port.outbound.persistence;

import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import reactor.core.publisher.*;

public interface PaymentOrderRepositoryPort {
    Mono<Void> applyWorkerStatus(com.miniecommerce.paymentorder.domain.event.PaymentWorkerExecuted event);

    Mono<PaymentOrderRecord> createIfAbsent(PaymentCommand command, PaymentStatus initial);

    Mono<PaymentOrderRecord> findByOrderId(Long id);


}
