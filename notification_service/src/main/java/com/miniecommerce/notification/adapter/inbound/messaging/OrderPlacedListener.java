package com.miniecommerce.notification.adapter.inbound.messaging;

import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class OrderPlacedListener {

    @KafkaListener(topics = "${app.kafka.topics.order-placed}",
            groupId = "${spring.kafka.consumer.group-id}")
    public void onOrderPlaced(String payload) {
        System.out.println("[notification_service] received order.placed event: " + payload);
    }
}
