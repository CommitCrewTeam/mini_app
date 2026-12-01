package com.miniecommerce.paymentexecutor.adapter.inbound.job;
import com.miniecommerce.paymentexecutor.app.service.PaymentService;
import com.miniecommerce.paymentexecutor.app.port.outbound.PaymentRepositoryPort;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
@Component
public class PaymentWorker {
    private final PaymentService service;
    private final PaymentRepositoryPort repository;
    private final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(getClass());
    public PaymentWorker(PaymentService service, PaymentRepositoryPort repository) {
        this.service=service; this.repository=repository;
    }
    // Preliminary deployment: one worker instance per service. Durable rows are the work queue.
    @Scheduled(fixedDelayString="${app.worker.delay-ms:1000}")
    public Mono<Void> tick() {
        return Mono.defer(() -> repository.pending().concatMap(row -> service.advance(row)
            .onErrorResume(error -> { log.warn("Payment step failed id={}; retained for retry",row.command().orderId(),error); return repository.defer(row.command().orderId()); }))
            .then());
    }
}
