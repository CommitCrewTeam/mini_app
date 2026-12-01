package com.miniecommerce.transaction.app.service;
import com.miniecommerce.transaction.app.port.inbound.PaymentUseCase;
import com.miniecommerce.transaction.app.port.outbound.PaymentRepositoryPort;
import com.miniecommerce.transaction.app.port.outbound.LedgerPort;
import com.miniecommerce.transaction.app.port.outbound.PaymentOrderPort;
import com.miniecommerce.transaction.domain.PaymentRecord;
import com.miniecommerce.common.payment.*;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;
@Service
public class PaymentService implements PaymentUseCase {
    private final PaymentRepositoryPort repository;
    public Mono<PaymentView> accept(PaymentCommand command) {
        return repository.create(command, PaymentStatus.HOLD_PENDING).map(PaymentRecord::view);
    }
    public Mono<PaymentView> find(String id) { return repository.find(id).map(PaymentRecord::view); }
    private final LedgerPort ledger;
    private final PaymentOrderPort payments;
    public PaymentService(PaymentRepositoryPort repository, LedgerPort ledger, PaymentOrderPort payments) {
        this.repository=repository; this.ledger=ledger; this.payments=payments;
    }
    public Mono<Void> advance(PaymentRecord row) {
        var c=row.command();
        return switch(row.status()) {
            case HOLD_PENDING -> ledger.hold(c)
                .flatMap(reply -> switch (reply.status()) {
                    case "HELD" -> repository.update(c.orderId(), PaymentStatus.PAYMENT_PENDING, reply.holdId(), null);
                    case "REJECTED" -> repository.update(c.orderId(), PaymentStatus.FAILED, reply.holdId(), null);
                    case "HOLD_PENDING" -> repository.update(c.orderId(), PaymentStatus.HOLD_PENDING, reply.holdId(), null);
                    default -> Mono.error(new IllegalStateException("Unexpected ledger hold status: " + reply.status()));
                })
                .onErrorResume(org.springframework.web.reactive.function.client.WebClientResponseException.UnprocessableEntity.class,
                    error -> repository.update(c.orderId(), PaymentStatus.FAILED, null, null));
            case PAYMENT_PENDING -> payments.submit(c).then(repository.update(c.orderId(), PaymentStatus.PROCESSING, row.holdId(), null));
            case PROCESSING, UNKNOWN -> payments.find(c.orderId()).flatMap(result -> {
                PaymentStatus next = switch(result.status()) {
                    case SUCCEEDED -> PaymentStatus.POST_PENDING;
                    case FAILED -> PaymentStatus.RELEASE_PENDING;
                    case UNKNOWN -> PaymentStatus.UNKNOWN;
                    default -> PaymentStatus.PROCESSING;
                };
                return repository.update(c.orderId(), next, row.holdId(), null);
            });
            case POST_PENDING -> ledger.post(c.orderId(), row.holdId()).flatMap(reply ->
                "POSTED".equals(reply.status())
                    ? repository.update(c.orderId(), PaymentStatus.SUCCEEDED, row.holdId(), reply.ledgerTxnId())
                    : "POST_PENDING".equals(reply.status()) ? repository.defer(c.orderId())
                    : Mono.error(new IllegalStateException("Ledger post needs attention: " + reply.status())));
            case RELEASE_PENDING -> ledger.release(c.orderId(), row.holdId()).flatMap(reply ->
                "RELEASED".equals(reply.status())
                    ? repository.update(c.orderId(), PaymentStatus.FAILED, row.holdId(), reply.ledgerTxnId())
                    : "RELEASE_PENDING".equals(reply.status()) ? repository.defer(c.orderId())
                    : Mono.error(new IllegalStateException("Ledger release needs attention: " + reply.status())));
            default -> Mono.empty();
        };
    }

}
