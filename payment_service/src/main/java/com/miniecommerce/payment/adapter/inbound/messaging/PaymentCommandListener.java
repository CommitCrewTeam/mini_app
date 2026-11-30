package com.miniecommerce.payment.adapter.inbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.ProcessPayment;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class PaymentCommandListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentCommandListener.class);

    private final ObjectMapper mapper;

    public PaymentCommandListener(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    @KafkaListener(topics = "${app.kafka.topics.payment-commands:payment.commands}",
            groupId = "${spring.kafka.consumer.group-id}")
    public void onPaymentCommand(String payload) {
        ProcessPayment command = toCommand(payload);
        log.info("Payment received orderId={}, customerId={}, amount={}, messageId={}",
                command.orderId(), command.customerId(), command.amount(), command.messageId());
    }

    private ProcessPayment toCommand(String payload) {
        try {
            return mapper.readValue(payload, ProcessPayment.class);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid payment command payload: " + e.getOriginalMessage(), e);
        }
    }
}
