package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Column;
import org.springframework.data.relational.core.mapping.Table;

@KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Lightweight R2DBC projection of order_outbox. The relational repository adds status, attempts and retry columns; this record carries only published message data for the relay.")
@Table("order_outbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class OrderOutboxEntity {

    @KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Stable message id reused on retry; becomes Kafka header message_id.")
    @Id
    private String id;

    @KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Business key (orderId) used as Kafka message key for ordering.")
    @Column("order_id")
    private String orderId;


    private String eventType;

    private String topic;

    private String payload;
}
