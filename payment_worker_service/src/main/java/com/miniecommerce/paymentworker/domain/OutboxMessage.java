package com.miniecommerce.paymentworker.domain;
public record OutboxMessage(String id, String aggregateId, String aggregateType, String messageKey,
    String eventType, String topic, String payload) {}
