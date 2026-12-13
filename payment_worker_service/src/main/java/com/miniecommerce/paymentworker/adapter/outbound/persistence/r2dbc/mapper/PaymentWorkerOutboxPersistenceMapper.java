package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity.PaymentWorkerOutboxEntity;
import com.miniecommerce.paymentworker.domain.PaymentWorkerOutboxMessage;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface PaymentWorkerOutboxPersistenceMapper {

    @Mapping(target = "paymentWorkerSagaVersion", ignore = true)
    PaymentWorkerOutboxMessage toDomain(PaymentWorkerOutboxEntity entity);
}
