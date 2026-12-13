package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.*;
import com.miniecommerce.order.domain.*;
import com.miniecommerce.order.domain.enums.*;
import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface OrderBatchPersistenceMapper {
    default OrderBatchImport toDomain(OrderBatchImportEntity row) {
        return new OrderBatchImport(row.id(), row.name(), OrderBatchImportStatus.valueOf(row.status()),
                normalizeError(row.error()), row.createdAt(), row.updatedAt());
    }

    default OrderBatchDraft toDomain(OrderBatchDraftEntity row) {
        return new OrderBatchDraft(row.id(), row.batchId(), row.rowNumber(), row.accountId(), row.productId(),
                row.quantity(), row.unitPrice(), row.shippingFee(), row.orderId(),
                OrderBatchDraftStatus.valueOf(row.status()), normalizeError(row.error()), row.createdAt(), row.updatedAt(), SagaStepFail.fromNames(row.sagaStepFail()));
    }

    default String normalizeError(String error) {
        return error == null || error.isBlank() ? null : error;
    }
}
