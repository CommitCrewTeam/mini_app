package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity.PaymentAttemptEntity;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;

import java.util.List;

import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface PaymentAttemptPersistenceMapper {

    @Mapping(target = "command.orderId", source = "id")
    @Mapping(target = "command.sourceAccount", source = "sourceAccount")
    @Mapping(target = "command.amount", source = "amount")
    @Mapping(target = "command.currency", source = "currency")
    @Mapping(target = "command.sagaStepFail", source = "sagaStepFail")
    @Mapping(target = "status", source = "status")
    @Mapping(target = "holdId", source = "holdId")
    @Mapping(target = "ledgerTxnId", source = "ledgerTxnId")
    @Mapping(target = "version", source = "version")
    PaymentAttemptRecord toDomain(PaymentAttemptEntity row);

    /**
     * text[] column carried through the saga; an empty array means no simulated failure.
     */
    default List<SagaStepFail> toSagaStepFail(String[] names) {
        return SagaStepFail.fromNames(names);
    }
}
