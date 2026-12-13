package com.miniecommerce.order.domain;

import com.miniecommerce.order.domain.enums.OrderBatchImportStatus;

import java.time.OffsetDateTime;
import java.util.List;

public class OrderBatchImport {

    private Long id;
    private String name;
    private OrderBatchImportStatus status;
    private String error;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public OrderBatchImport() {
    }

    public OrderBatchImport(Long id, String name, OrderBatchImportStatus status,
                            String error, OffsetDateTime createdAt, OffsetDateTime updatedAt) {
        this.id = id;
        this.name = name;
        this.status = status;
        this.error = error;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static OrderBatchImport uploading(String uploadFileName) {
        OffsetDateTime now = OffsetDateTime.now();
        return new OrderBatchImport(null, uploadFileName, OrderBatchImportStatus.UPLOAD_IN_PROGRESS,
                null, now, now);
    }

    public static OrderBatchImportStatusTransition approvalStartTransition() {
        return new OrderBatchImportStatusTransition(
                List.of(OrderBatchImportStatus.PENDING, OrderBatchImportStatus.APPROVE_FAILED),
                OrderBatchImportStatus.APPROVE_IN_PROGRESS);
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public OrderBatchImportStatus getStatus() {
        return status;
    }

    public void setStatus(OrderBatchImportStatus status) {
        this.status = status;
    }

    public String getError() {
        return error;
    }

    public void setError(String error) {
        this.error = error;
    }

    public OffsetDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(OffsetDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public OffsetDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(OffsetDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public record OrderBatchImportStatusTransition(
            List<OrderBatchImportStatus> allowedStatuses,
            OrderBatchImportStatus nextStatus) {
    }
}
