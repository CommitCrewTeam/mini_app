package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
@Table("payment_order")
public record PaymentOrderEntity(@Id Long id, Long sourceAccountId, long amount, String currency,
    String status, String holdId, String ledgerTxnId, long sagaVersion, String sagaState) {}
