package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
@Table("payment_worker_outbox")
public record PaymentWorkerOutboxEntity(@Id String id, String aggregateId, String aggregateType, String messageKey,
    String eventType, String topic, String payload) {}
