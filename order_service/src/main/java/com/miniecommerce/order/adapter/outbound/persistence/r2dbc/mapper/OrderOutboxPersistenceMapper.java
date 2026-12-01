package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderOutboxEntity;
import com.miniecommerce.order.domain.OutboxMessage;
import org.mapstruct.Mapper;
@Mapper(componentModel = "spring")
public interface OrderOutboxPersistenceMapper {
  OutboxMessage toDomain(OrderOutboxEntity entity);
}
