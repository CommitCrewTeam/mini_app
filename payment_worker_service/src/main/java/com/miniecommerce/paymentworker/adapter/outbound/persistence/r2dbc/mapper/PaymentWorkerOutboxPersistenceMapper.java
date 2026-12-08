package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity.PaymentWorkerOutboxEntity;
import com.miniecommerce.paymentworker.domain.OutboxMessage;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface PaymentWorkerOutboxPersistenceMapper {

  OutboxMessage toDomain(PaymentWorkerOutboxEntity entity);
}
