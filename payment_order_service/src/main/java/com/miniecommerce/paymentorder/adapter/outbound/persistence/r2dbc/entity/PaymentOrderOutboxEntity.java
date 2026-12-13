package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Outbox row waiting for the publishing job to send it to Kafka.
 */
@KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Payment-order outbox carries worker commands and order payment results. The unique (order_id, event_type) rule ensures one worker command and one PaymentOrderResolved per order.")
@Table("payment_order_outbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentOrderOutboxEntity {

    @KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Surrogate outbox row id; relay publishes by id.")
    @Id
    private Long id;
    @KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Business key (orderId) used as Kafka message key for ordering.")
    @Column("order_id")
    private Long orderId;
    private String eventType;
    private String topic;
    private String payload;
}
