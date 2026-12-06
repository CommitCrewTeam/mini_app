package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity.PaymentWorkerOutboxEntity;
import com.miniecommerce.paymentworker.domain.OutboxMessage;
import org.springframework.stereotype.Component;

@Component
public class PaymentWorkerOutboxPersistenceMapper {
  public OutboxMessage toDomain(PaymentWorkerOutboxEntity entity) {
    return new OutboxMessage(entity.id(), entity.aggregateId(), entity.aggregateType(),
        entity.messageKey(), entity.eventType(), entity.topic(), entity.payload());
  }
}
