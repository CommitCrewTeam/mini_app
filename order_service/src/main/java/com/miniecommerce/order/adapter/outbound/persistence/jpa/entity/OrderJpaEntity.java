package com.miniecommerce.order.adapter.outbound.persistence.jpa.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * Blocking write side of {@code orders} used by the batch approval flow.
 */
@Entity
@Table(name = "orders")
public class OrderJpaEntity {

    /**
     * {@code orders} is BIGSERIAL, so the sequence already exists. Allocation size 1 keeps
     * batch-assigned ids dense and lets callers rely on the id right after persist.
     */
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "orders_id_gen")
    @SequenceGenerator(name = "orders_id_gen", sequenceName = "orders_id_seq", allocationSize = 1)
    public Long id;

    @Column(name = "customer_id", nullable = false)
    public Long customerId;

    @Column(nullable = false)
    public String status;

    @Column(name = "shipping_fee", nullable = false)
    public long shippingFee;

    @Column(name = "total_amount", nullable = false)
    public long totalAmount;

    @Column(name = "created_at", nullable = false)
    public LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    public LocalDateTime updatedAt;

    @Column(name = "batch_id")
    public Long batchId;

    @JdbcTypeCode(SqlTypes.ARRAY)
    @Column(name = "saga_step_fail", columnDefinition = "text[]", nullable = false)
    public String[] sagaStepFail;

    @Column(columnDefinition = "text")
    public String error;
}
