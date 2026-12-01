package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
@Table("order_outbox")
public record OrderOutboxEntity(@Id String id, String aggregateId, String aggregateType, String messageKey,
    String eventType, String topic, String payload) {}
