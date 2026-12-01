package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentMethodEntity;
import com.miniecommerce.paymentorder.domain.PaymentMethod;
import org.springframework.stereotype.Component;
@Component
public class PaymentMethodPersistenceMapper {
  public PaymentMethod toDomain(PaymentMethodEntity entity) {
    return new PaymentMethod(entity.id(), entity.code(), entity.name(), entity.active());
  }
}
