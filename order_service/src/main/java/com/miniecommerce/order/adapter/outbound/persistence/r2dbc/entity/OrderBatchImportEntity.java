package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity;

import java.time.OffsetDateTime;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table("order_batch_import")
public record OrderBatchImportEntity(@Id Long id,
        String name,
        String status,
        String error,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt) {
}
