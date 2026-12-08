package com.miniecommerce.paymentorder.domain;
public record OutboxMessage(Long id, Long aggregateId, String aggregateType, String messageKey,
    String eventType, String topic, String payload) {}
