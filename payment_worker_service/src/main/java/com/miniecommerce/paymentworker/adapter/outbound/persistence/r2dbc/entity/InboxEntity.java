package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity;

import java.util.UUID;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.data.relational.core.mapping.Table;

/**
 * Placeholder type for the inbox table. Only the custom insert is used; the database key is
 * (consumer, event_id).
 */
@Table("inbox")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class InboxEntity {

    private String consumer;
    private UUID eventId;
}
