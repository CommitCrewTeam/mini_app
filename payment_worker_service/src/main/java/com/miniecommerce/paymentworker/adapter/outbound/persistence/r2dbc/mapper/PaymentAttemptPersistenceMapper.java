package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentCommand;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentStatus;
import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity.PaymentAttemptEntity;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import org.springframework.stereotype.Component;

@Component
public class PaymentAttemptPersistenceMapper {

  public PaymentAttemptRecord toDomain(PaymentAttemptEntity row) {
    return new PaymentAttemptRecord(
        new PaymentCommand(row.id(), row.sourceAccount(), row.amount(), row.currency()),
        PaymentStatus.valueOf(row.status()),
        row.holdId(),
        row.ledgerTxnId(), row.version());
  }
}
