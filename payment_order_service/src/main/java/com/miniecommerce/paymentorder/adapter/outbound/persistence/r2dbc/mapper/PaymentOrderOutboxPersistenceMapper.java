package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentOrderOutboxEntity;
import com.miniecommerce.paymentorder.domain.PaymentOrderOutboxMessage;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface PaymentOrderOutboxPersistenceMapper {

    PaymentOrderOutboxMessage toDomain(PaymentOrderOutboxEntity entity);
}
