package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentOrderOutboxEntity;
import com.miniecommerce.paymentorder.domain.OutboxMessage;
import org.springframework.stereotype.Component;

@Component
public class PaymentOrderOutboxPersistenceMapper {
  public OutboxMessage toDomain(PaymentOrderOutboxEntity entity) {
    return new OutboxMessage(entity.id(), entity.aggregateId(), entity.aggregateType(),
        entity.messageKey(), entity.eventType(), entity.topic(), entity.payload());
  }
}
