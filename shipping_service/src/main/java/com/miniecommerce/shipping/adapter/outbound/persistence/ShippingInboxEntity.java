package com.miniecommerce.shipping.adapter.outbound.persistence;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "inbox")
@IdClass(ShippingInboxId.class)
public class ShippingInboxEntity {

    @Id
    @Column(nullable = false, length = 100)
    public String consumer;

    @Id
    @Column(name = "event_id", nullable = false)
    public Long eventId;

    @Column(name = "processed_at", nullable = false)
    public OffsetDateTime processedAt;
}
