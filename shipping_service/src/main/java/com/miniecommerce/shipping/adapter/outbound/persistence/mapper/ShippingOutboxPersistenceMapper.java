package com.miniecommerce.shipping.adapter.outbound.persistence.mapper;

import com.miniecommerce.shipping.adapter.outbound.persistence.ShippingOutboxJpaEntity;
import com.miniecommerce.shipping.domain.ShippingOutboxMessage;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface ShippingOutboxPersistenceMapper {

    ShippingOutboxMessage toMessage(ShippingOutboxJpaEntity entity);
}
