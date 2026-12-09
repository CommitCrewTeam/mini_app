package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/** One payment order row; the id is the order id, so it doubles as the idempotency key. */
@Table("payment_order")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentOrderEntity {

  @Id private Long id;
  private Long sourceAccountId;
  private long amount;
  private String currency;
  private String status;
  private String holdId;
  private String ledgerTxnId;
  private long sagaVersion;
  private String sagaState;
  private String[] sagaStepFail;
}
