package com.miniecommerce.shipping.adapter.outbound.persistence;

import jakarta.persistence.*;

import java.time.OffsetDateTime;

@Entity
@Table(name = "shipments")
public class ShipmentEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "order_id", nullable = false)
    public Long orderId;

    @Column(nullable = false, length = 32)
    public String status;

    @Column(name = "shipping_method_code", length = 64)
    public String shippingMethodCode;

    @Column(name = "tracking_number", length = 128)
    public String trackingNumber;

    @Column(columnDefinition = "text")
    public String note;

    @Column(name = "created_at", nullable = false)
    public OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    public OffsetDateTime updatedAt;
}
