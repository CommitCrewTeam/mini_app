package com.miniecommerce.shipping.adapter.outbound.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import java.time.OffsetDateTime;

@KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Shipping outbox follows the same transactional outbox pattern as order. It stores shipment result replies so Kafka publish survives a shipping_service restart. Unique (order_id, event_type) prevents duplicate replies.")
@Entity
@Table(name = "shipping_outbox")
public class ShippingOutboxJpaEntity {

    @Id
    @Column(length = 64)
    public String id;

    @Column(name = "order_id", nullable = false, length = 64)
    public String orderId;


    @Column(nullable = false)
    public String topic;


    @Column(name = "event_type", nullable = false, length = 100)
    public String eventType;

    @Column(nullable = false, columnDefinition = "text")
    public String payload;

    @Column(nullable = false, length = 20)
    public String status;

    @Column(name = "created_at", nullable = false)
    public OffsetDateTime createdAt;

    @Column(name = "published_at")
    public OffsetDateTime publishedAt;

    @Column(nullable = false)
    public int attempts;

    @Column(name = "next_attempt_at", nullable = false)
    public OffsetDateTime nextAttemptAt;

    @Column(name = "last_error", columnDefinition = "text")
    public String lastError;

    public static ShippingOutboxJpaEntity pending(
            String id, String orderId, String topic, String eventType, String payload) {
        ShippingOutboxJpaEntity message = new ShippingOutboxJpaEntity();
        message.id = id;
        message.orderId = orderId;
        message.topic = topic;
        message.eventType = eventType;
        message.payload = payload;
        message.status = "PENDING";
        message.createdAt = OffsetDateTime.now();
        message.attempts = 0;
        message.nextAttemptAt = message.createdAt;
        return message;
    }
}
