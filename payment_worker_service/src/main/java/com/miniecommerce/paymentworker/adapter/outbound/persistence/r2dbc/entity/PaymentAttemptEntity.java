package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/**
 * One payment attempt; the id is the order id, so it doubles as the idempotency key.
 */
@Table("payment_attempt")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentAttemptEntity {

    @Id
    private String id;
    private Long sourceAccount;
    private long amount;
    private String currency;
    private String status;
    private String holdId;
    private String ledgerTxnId;
    private long version;
    private String[] sagaStepFail;
}
