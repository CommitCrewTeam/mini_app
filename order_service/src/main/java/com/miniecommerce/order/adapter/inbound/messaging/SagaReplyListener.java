package com.miniecommerce.order.adapter.inbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.ProcessPayment;
import com.miniecommerce.common.messaging.StockReserved;
import com.miniecommerce.order.app.port.outbound.LoadOrderPort;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class SagaReplyListener {

    private static final Logger log = LoggerFactory.getLogger(SagaReplyListener.class);

    private final ObjectMapper mapper;
    private final LoadOrderPort loadOrderPort;
    private final KafkaTemplate<String, String> kafka;
    private final String paymentCommandsTopic;

    public SagaReplyListener(ObjectMapper mapper, LoadOrderPort loadOrderPort,
                             KafkaTemplate<String, String> kafka,
                             @Value("${app.kafka.topics.payment-commands:payment.commands}") String paymentCommandsTopic) {
        this.mapper = mapper;
        this.loadOrderPort = loadOrderPort;
        this.kafka = kafka;
        this.paymentCommandsTopic = paymentCommandsTopic;
    }

    @KafkaListener(topics = "${app.kafka.topics.saga-replies:saga.replies}",
            groupId = "${spring.kafka.consumer.group-id}")
    public void onSagaReply(String payload) {
        StockReserved reply = toReply(payload);
        if (!StockReserved.RESERVED.equals(reply.status())) {
            log.info("Saga reply ignored orderId={}, status={}", reply.orderId(), reply.status());
            return;
        }

        OrderAggregateRoot order = loadOrderPort.findById(reply.orderId())
                .orElseThrow(() -> new IllegalStateException("Order not found: " + reply.orderId()));
        ProcessPayment command = new ProcessPayment(
                UUID.randomUUID().toString(),
                order.getId(),
                order.getCustomerId(),
                order.totalAmount().getAmount(),
                1);

        try {
            kafka.send(paymentCommandsTopic, order.getId(), mapper.writeValueAsString(command))
                    .get(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing payment command", e);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot publish payment command for orderId=" + order.getId(), e);
        }
        log.info("Published payment command orderId={}, amount={}", order.getId(), command.amount());
    }

    private StockReserved toReply(String payload) {
        try {
            return mapper.readValue(payload, StockReserved.class);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("Invalid saga reply payload: " + e.getOriginalMessage(), e);
        }
    }
}
