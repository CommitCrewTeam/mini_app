package com.miniecommerce.paymentexecutor.app.service;
import com.miniecommerce.paymentexecutor.app.port.inbound.PaymentUseCase;
import com.miniecommerce.paymentexecutor.app.port.outbound.PaymentRepositoryPort;
import com.miniecommerce.paymentexecutor.app.port.outbound.PartnerPort;
import com.miniecommerce.paymentexecutor.domain.PaymentRecord;
import com.miniecommerce.common.payment.*;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
@Service
public class PaymentService implements PaymentUseCase {
    private final PaymentRepositoryPort repository;
    public Mono<PaymentView> accept(PaymentCommand command) {
        return repository.create(command, PaymentStatus.PENDING).map(PaymentRecord::view);
    }
    public Mono<PaymentView> find(String id) { return repository.find(id).map(PaymentRecord::view); }
    private final PartnerPort partner;
    public PaymentService(PaymentRepositoryPort repository, PartnerPort partner) {
        this.repository=repository; this.partner=partner;
    }
    public Mono<Void> advance(PaymentRecord row) {
        String id=row.command().orderId();
        if (row.status() == PaymentStatus.SENT || row.status() == PaymentStatus.UNKNOWN) {
            // Query the same reference after timeout/restart; never submit the payment again.
            return partner.find(id).timeout(java.time.Duration.ofSeconds(5))
                .defaultIfEmpty(PaymentStatus.UNKNOWN).onErrorReturn(PaymentStatus.UNKNOWN)
                .flatMap(status -> repository.update(id,status.terminal()?status:PaymentStatus.UNKNOWN,null,null));
        }
        if (row.status() != PaymentStatus.PENDING) return Mono.empty();
        return repository.claim(id).flatMap(claimed -> !claimed ? Mono.empty() :
            partner.execute(row.command()).timeout(java.time.Duration.ofSeconds(5))
                .defaultIfEmpty(PaymentStatus.UNKNOWN)
                .onErrorReturn(PaymentStatus.UNKNOWN)
                .flatMap(status -> repository.update(id,
                    status.terminal() ? status : PaymentStatus.UNKNOWN, null, null)));
    }

}
