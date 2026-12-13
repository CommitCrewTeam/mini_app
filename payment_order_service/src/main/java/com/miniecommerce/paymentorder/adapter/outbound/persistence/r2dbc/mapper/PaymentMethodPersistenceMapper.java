package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentMethodEntity;
import com.miniecommerce.paymentorder.domain.PaymentMethod;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface PaymentMethodPersistenceMapper {

    PaymentMethod toDomain(PaymentMethodEntity entity);
}
