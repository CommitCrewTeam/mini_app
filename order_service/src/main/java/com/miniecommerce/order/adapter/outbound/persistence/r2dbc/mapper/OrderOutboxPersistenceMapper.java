package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderOutboxEntity;
import com.miniecommerce.order.domain.OrderOutboxMessage;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface OrderOutboxPersistenceMapper {
    OrderOutboxMessage toDomain(OrderOutboxEntity entity);
}
