package com.miniecommerce.paymentworker.adapter.inbound.job;

import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentAttemptRepositoryPort;
import com.miniecommerce.paymentworker.app.service.PaymentWorkerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

@Component
public class PaymentWorkerPollingJob {
    private static final Logger log = LoggerFactory.getLogger(PaymentWorkerPollingJob.class);
    private final PaymentWorkerService paymentService;
    private final PaymentAttemptRepositoryPort paymentRepository;

    public PaymentWorkerPollingJob(
            PaymentWorkerService paymentService, PaymentAttemptRepositoryPort paymentRepository) {
        this.paymentService = paymentService;
        this.paymentRepository = paymentRepository;
    }

    // Each scheduler run reads fresh rows and processes one step per payment, in order.
    // Run one instance of this job per service in the current deployment model.
    @Scheduled(
            fixedDelayString = "${app.payment-worker.poll-delay-ms:${app.worker.delay-ms:1000}}")
    @FlowStep(
            flow = "place_order",
            id = "payment_worker.poll",
            next = {
                    @FlowNext(step = "payment_worker.process", via = FlowTransport.LOCAL, when = "For each unfinished attempt")
            })
    public Mono<Void> processUnfinishedPaymentAttempts() {
        return Mono.defer(
                () ->
                        paymentRepository
                                .findUnfinishedPaymentAttempts()
                                .concatMap(payment -> paymentService.processNextPaymentStep(payment)
                                        .onErrorResume(error -> {
                                            String orderId = payment.command().orderId();
                                            log.warn(
                                                    "Payment processing failed for orderId={}; retained for the next polling run",
                                                    orderId,
                                                    error);
                                            return paymentRepository.markForRetry(orderId);
                                        }))
                                .then());
    }
}
