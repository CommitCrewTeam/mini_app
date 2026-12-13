package com.miniecommerce.transaction.adapter.outbound.persistence.r2dbc.entity;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("payment_transaction")
public record PaymentTransactionEntity(
        @Id String id,
        Long sourceAccount,
        Long settlementAccount,
        long amount,
        String currency,
        String status,
        String holdId,
        String ledgerTxnId,
        String[] sagaStepFail) {
}
