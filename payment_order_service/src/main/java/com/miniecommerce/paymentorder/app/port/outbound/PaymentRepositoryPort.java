package com.miniecommerce.paymentorder.app.port.outbound;
import com.miniecommerce.paymentorder.domain.PaymentRecord;
import com.miniecommerce.common.payment.*;
import reactor.core.publisher.*;
public interface PaymentRepositoryPort {
    Mono<Void> defer(String id);
    Mono<PaymentRecord> create(PaymentCommand command, PaymentStatus initial);
    Mono<PaymentRecord> find(String id);
    Flux<PaymentRecord> pending();
    Mono<Void> update(String id, PaymentStatus status, String holdId, String ledgerTxnId);
}
