package com.miniecommerce.inventory.adapter.outbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.StockReserved;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Component
public class SagaReplyPublisher {

    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String sagaRepliesTopic;

    public SagaReplyPublisher(KafkaTemplate<String, String> kafka, ObjectMapper mapper,
                              @Value("${app.kafka.topics.saga-replies:saga.replies}") String sagaRepliesTopic) {
        this.kafka = kafka;
        this.mapper = mapper;
        this.sagaRepliesTopic = sagaRepliesTopic;
    }

    public void stockReserved(String orderId) {
        StockReserved reply = new StockReserved(
                UUID.randomUUID().toString(), orderId, StockReserved.RESERVED, 1);
        try {
            kafka.send(sagaRepliesTopic, orderId, mapper.writeValueAsString(reply))
                    .get(15, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while publishing stock reserved reply", e);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot publish stock reserved reply for orderId=" + orderId, e);
        }
    }
}
