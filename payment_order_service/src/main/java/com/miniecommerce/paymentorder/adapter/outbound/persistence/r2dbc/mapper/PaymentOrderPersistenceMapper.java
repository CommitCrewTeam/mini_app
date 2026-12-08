package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.mapper;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentOrderEntity;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import org.springframework.stereotype.Component;
@Component
public class PaymentOrderPersistenceMapper {
  public PaymentOrderRecord toDomain(PaymentOrderEntity row) {
    return new PaymentOrderRecord(new PaymentCommand(row.id(), row.sourceAccountId(), row.amount(), row.currency()),
        PaymentStatus.valueOf(row.status()), row.holdId(), row.ledgerTxnId(), row.sagaVersion(), row.sagaState());
  }
}
