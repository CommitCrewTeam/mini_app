package com.miniecommerce.paymentworker.app.service;

import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentView;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface PaymentAttemptRecordMapper {

    @Mapping(target = "id", source = "command.orderId")
    @Mapping(target = "ledgerHoldId", source = "holdId")
    PaymentView toView(PaymentAttemptRecord record);
}
