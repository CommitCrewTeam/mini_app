package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.relational.core.mapping.Table;

// Only custom insert is used; the database key is (consumer, event_id).
@KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Inbox stores processed event ids per consumer. PK (consumer, event_id) makes Kafka redelivery idempotent: a duplicate event is ignored and does not re-run the business update.")
@Table("inbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class InboxEntity {

    @KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Consumer name, part of the inbox primary key.")
    private String consumer;

    @KeyTakeWay(type = KeyTakeWayType.PERSISTENCE, message = "Event id from Kafka header message_id, part of the inbox primary key.")
    private Long eventId;
}
