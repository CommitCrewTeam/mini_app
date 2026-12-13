package com.miniecommerce.paymentorder.app.service;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.app.port.inbound.PaymentOrderUseCase;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderRepositoryPort;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/**
 * Intake and queries only; this service does not poll or execute payment steps.
 */
@Service
public class PaymentOrderWorkflowService implements PaymentOrderUseCase {
    private final PaymentOrderRepositoryPort paymentOrderRepository;
    private final PaymentOrderRecordMapper mapper;

    public PaymentOrderWorkflowService(PaymentOrderRepositoryPort paymentOrderRepository,
                                       PaymentOrderRecordMapper mapper) {
        this.paymentOrderRepository = paymentOrderRepository;
        this.mapper = mapper;
    }

    @FlowStep(flow = "place_order", id = "payment_order.create")
    public Mono<PaymentView> createPaymentOrder(PaymentCommand command) {
        return paymentOrderRepository
                .createIfAbsent(command, PaymentStatus.PENDING)
                .map(mapper::toView);
    }

    @FlowStep(flow = "place_order", id = "payment_order.find")
    public Mono<PaymentView> findByOrderId(Long orderId) {
        return paymentOrderRepository.findByOrderId(orderId).map(mapper::toView);
    }
}
