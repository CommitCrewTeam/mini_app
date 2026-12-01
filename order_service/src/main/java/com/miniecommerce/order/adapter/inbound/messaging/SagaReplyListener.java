package com.miniecommerce.order.adapter.inbound.messaging;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.StockReserved;
import com.miniecommerce.order.app.service.OrderPaymentService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
@Component
public class SagaReplyListener {
    private final ObjectMapper mapper;
    private final OrderPaymentService service;
    public SagaReplyListener(ObjectMapper mapper,OrderPaymentService service) {this.mapper=mapper;this.service=service;}
    @KafkaListener(topics="${app.kafka.topics.saga-replies:saga.replies}",groupId="${spring.kafka.consumer.group-id}")
    public void onSagaReply(String payload) throws Exception {
        StockReserved reply=mapper.readValue(payload,StockReserved.class);
        if(reply.schemaVersion()!=1) throw new IllegalArgumentException("Unsupported saga schema");
        // Only the Kafka consumer thread waits: acknowledge after the durable DB write.
        // Matches inventory's listener boundary; HTTP and all business IO remain reactive.
        if(StockReserved.RESERVED.equals(reply.status())) service.stockReserved(reply.orderId()).block();
    }
}
