package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity;

import java.util.UUID;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("payment_attempt")
public record PaymentAttemptEntity(
    @Id String id,
    UUID sourceAccount,
    long amount,
    String currency,
    String status,
    String holdId,
    String ledgerTxnId, long version) {}
