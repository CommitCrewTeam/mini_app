package com.miniecommerce.order.adapter.outbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.messaging.ReserveStock;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.order.app.port.outbound.PublishOrderEventPort;
import com.miniecommerce.order.domain.event.OrderPlacedEvent;
import org.springframework.r2dbc.core.DatabaseClient;
import reactor.core.publisher.Mono;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Component
public class OrderOutboxAdapter implements PublishOrderEventPort {
    private final DatabaseClient db;
    private final ObjectMapper mapper;
    private final String orderTopic;
    private final String inventoryTopic;

    public OrderOutboxAdapter(DatabaseClient db, ObjectMapper mapper,
            @Value("${app.kafka.topics.order-placed}") String orderTopic,
            @Value("${app.kafka.topics.inventory-commands:inventory.commands}") String inventoryTopic) {
        this.db = db;
        this.mapper = mapper;
        this.orderTopic = orderTopic;
        this.inventoryTopic = inventoryTopic;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Mono<Void> publishOrderCreated(OrderPlacedEvent event) {
        if (event.items().isEmpty()) throw new AppException(ErrorCode.BAD_REQUEST, "Order must contain items");
        var items = event.items().stream().map(item -> {
            long id;
            try {
                id = Long.parseLong(item.productId());
            } catch (NumberFormatException e) {
                throw new AppException(ErrorCode.BAD_REQUEST, "productId must be a numeric inventory phone ID");
            }
            if (id <= 0 || item.quantity() <= 0) throw new AppException(ErrorCode.BAD_REQUEST, "Invalid stock item");
            return new ReserveStock.Item(id, item.quantity());
        }).toList();
        String messageId = UUID.randomUUID().toString();
        return append(event.eventId(), event.orderId(), orderTopic, event).then(
                append(messageId, event.orderId(), inventoryTopic, new ReserveStock(messageId, event.orderId(), 1, items)));
    }

    private Mono<Void> append(String id, String orderId, String topic, Object event) {
        try {
            return db.sql("INSERT INTO order_outbox (id,aggregate_id,topic,payload) VALUES (:id,:orderId,:topic,:payload)")
                .bind("id",id).bind("orderId",orderId).bind("topic",topic)
                .bind("payload",mapper.writeValueAsString(event)).fetch().rowsUpdated().then();
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize outbox message", e);
        }
    }
}
