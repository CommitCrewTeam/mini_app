package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity;
import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.data.relational.core.mapping.Column;
@Table("payment_methods")
public record PaymentMethodEntity(@Id Long id, String code, String name, @Column("is_active") boolean active) {}
