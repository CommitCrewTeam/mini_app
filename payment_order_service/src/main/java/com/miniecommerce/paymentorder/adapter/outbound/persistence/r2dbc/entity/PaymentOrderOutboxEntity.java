package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
@Table("payment_order_outbox")
public record PaymentOrderOutboxEntity(@Id Long id, Long aggregateId, String aggregateType, String messageKey,
    String eventType, String topic, String payload) {}
