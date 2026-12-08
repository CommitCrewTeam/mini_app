package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentOrderEntity;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import java.util.List;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface PaymentOrderPersistenceMapper {

  @Mapping(target = "command.orderId", source = "id")
  @Mapping(target = "command.sourceAccountId", source = "sourceAccountId")
  @Mapping(target = "command.amount", source = "amount")
  @Mapping(target = "command.currency", source = "currency")
  @Mapping(target = "command.sagaStepFail", source = "sagaStepFail")
  @Mapping(target = "status", source = "status")
  @Mapping(target = "holdId", source = "holdId")
  @Mapping(target = "ledgerTxnId", source = "ledgerTxnId")
  @Mapping(target = "sagaVersion", source = "sagaVersion")
  @Mapping(target = "sagaState", source = "sagaState")
  PaymentOrderRecord toDomain(PaymentOrderEntity row);

  /** text[] column carried through the saga; an empty array means no simulated failure. */
  default List<SagaStepFail> toSagaStepFail(String[] names) {
    return SagaStepFail.fromNames(names);
  }
}
