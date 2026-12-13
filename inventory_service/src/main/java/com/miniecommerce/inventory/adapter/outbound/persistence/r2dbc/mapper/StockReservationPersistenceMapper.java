package com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc.entity.StockReservationEntity;
import com.miniecommerce.inventory.domain.StockReservation;
import org.springframework.stereotype.Component;

@Component
public class StockReservationPersistenceMapper {

    public StockReservation toDomain(StockReservationEntity entity) {
        return new StockReservation(
                entity.orderId(), entity.messageId(), entity.fingerprint(), entity.status());
    }
}
