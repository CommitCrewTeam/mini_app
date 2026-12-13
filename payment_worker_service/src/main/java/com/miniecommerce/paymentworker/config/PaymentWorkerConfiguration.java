package com.miniecommerce.paymentworker.config;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.common.saga.SagaFailInjection;
import org.springframework.context.annotation.*;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration
@EnableScheduling
@SagaFailInjection(step = SagaStepFail.PAYMENT,
        topic = "${app.kafka.topics.worker-reply:payment_worker.execute_order.reply.payment_order}",
        eventType = "PaymentWorkerExecuted")
public class PaymentWorkerConfiguration {
}
