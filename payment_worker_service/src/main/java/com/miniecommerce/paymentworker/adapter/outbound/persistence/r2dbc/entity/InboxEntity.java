package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity;

import java.util.UUID;
import org.springframework.data.relational.core.mapping.Table;

// Only custom insert is used; the database key is (consumer, event_id).
@Table("inbox")
public record InboxEntity(String consumer, UUID eventId) {}
