package com.miniecommerce.paymentorder.app.service;
import com.miniecommerce.paymentorder.app.port.inbound.PaymentUseCase;
import com.miniecommerce.paymentorder.app.port.outbound.PaymentRepositoryPort;
import com.miniecommerce.paymentorder.app.port.outbound.ExecutorPort;
import com.miniecommerce.paymentorder.domain.PaymentRecord;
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
    private final ExecutorPort executor;
    public PaymentService(PaymentRepositoryPort repository, ExecutorPort executor) {
        this.repository=repository; this.executor=executor;
    }
    public Mono<Void> advance(PaymentRecord row) {
        Mono<PaymentView> result = row.status() == PaymentStatus.PENDING
            ? executor.submit(row.command()) : executor.find(row.command().orderId());
        return result.flatMap(view -> repository.update(row.command().orderId(),
            view.status() == PaymentStatus.PENDING ? PaymentStatus.PROCESSING : view.status(), null, null));
    }

}
