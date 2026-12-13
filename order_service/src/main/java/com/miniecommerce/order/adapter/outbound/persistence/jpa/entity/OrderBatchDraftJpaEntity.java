package com.miniecommerce.order.adapter.outbound.persistence.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.OffsetDateTime;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "order_batch_draft")
public class OrderBatchDraftJpaEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    @Column(name = "batch_id", nullable = false)
    public Long batchId;

    @Column(name = "row_number", nullable = false)
    public long rowNumber;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "saga_step_fail", columnDefinition = "text[]", nullable = false)
    public String[] sagaStepFail;

    @Column(name = "account_id", nullable = false)
    public Long accountId;

    @Column(name = "product_id", nullable = false, length = 36)
    public String productId;

    @Column(nullable = false)
    public int quantity;

    @Column(name = "unit_price", nullable = false)
    public long unitPrice;

    @Column(name = "shipping_fee", nullable = false)
    public long shippingFee;

    @Column(name = "order_id")
    public Long orderId;

    @Column(nullable = false)
    public String status;

    @Column(columnDefinition = "text")
    public String error;

    @Column(name = "created_at", nullable = false)
    public OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    public OffsetDateTime updatedAt;
}
