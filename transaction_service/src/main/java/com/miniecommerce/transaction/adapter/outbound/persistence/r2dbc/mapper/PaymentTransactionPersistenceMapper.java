package com.miniecommerce.transaction.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.transaction.domain.PaymentTransactionPojo.PaymentCommand;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.PaymentStatus;
import com.miniecommerce.transaction.adapter.outbound.persistence.r2dbc.entity.PaymentTransactionEntity;
import com.miniecommerce.transaction.domain.PaymentTransactionRecord;
import org.springframework.stereotype.Component;

@Component
public class PaymentTransactionPersistenceMapper {

  public PaymentTransactionRecord toDomain(PaymentTransactionEntity row) {
    return new PaymentTransactionRecord(
        new PaymentCommand(row.id(), row.sourceAccount(), row.amount(), row.currency()),
        PaymentStatus.valueOf(row.status()),
        row.holdId(),
        row.ledgerTxnId(),
        row.settlementAccount());
  }
}
