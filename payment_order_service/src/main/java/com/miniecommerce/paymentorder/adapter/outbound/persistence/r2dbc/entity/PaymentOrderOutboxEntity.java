package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

/** Outbox row waiting for the publishing job to send it to Kafka. */
@Table("payment_order_outbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentOrderOutboxEntity {

  @Id private Long id;
  private Long aggregateId;
  private String aggregateType;
  private String messageKey;
  private String eventType;
  private String topic;
  private String payload;
}
