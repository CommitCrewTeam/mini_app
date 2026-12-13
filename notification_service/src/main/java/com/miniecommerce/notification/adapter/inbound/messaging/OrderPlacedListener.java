package com.miniecommerce.notification.adapter.inbound.messaging;

import com.miniecommerce.common.anotation.flow.FlowStep;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderPlacedListener {

    @KafkaListener(topics = "${app.kafka.topics.order-placed}",
            groupId = "${spring.kafka.consumer.group-id}")
    @FlowStep(
            flow = "place_order",
            id = "order.order_placed.command.notification")
    public void onOrderPlaced(String payload) {
        System.out.println("[notification_service] received order.placed event: " + payload);
    }
}
