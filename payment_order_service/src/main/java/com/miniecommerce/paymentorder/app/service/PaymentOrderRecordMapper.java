package com.miniecommerce.paymentorder.app.service;

import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.PaymentView;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface PaymentOrderRecordMapper {

    @Mapping(target = "id", source = "command.orderId")
    @Mapping(target = "ledgerHoldId", source = "holdId")
    PaymentView toView(PaymentOrderRecord record);
}
