package com.miniecommerce.order.adapter.outbound.persistence.jpa.mapper;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderBatchDraftJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderItemJpaEntity;
import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderJpaEntity;
import com.miniecommerce.order.domain.OrderBatchDraft;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.List;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.InjectionStrategy;

/**
 * Entity/domain mapping for the blocking batch write side. The {@code text[]} column is
 * mapped through the {@link SagaStepFail} name conversion methods below.
 */
@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface OrderBatchJpaMapper {

    /* Domain read side ------------------------------------------------------ */

    OrderBatchDraft toDomain(OrderBatchDraftJpaEntity row);

    /* New rows written by the jobs ------------------------------------------ */

    /**
     * Draft row inserted by the upload job: always PENDING, no order yet.
     */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "orderId", ignore = true)
    @Mapping(target = "status", constant = "PENDING")
    @Mapping(target = "batchId", source = "batchId")
    @Mapping(target = "createdAt", source = "now")
    @Mapping(target = "updatedAt", source = "now")
    @Mapping(target = "rowNumber", source = "draft.rowNumber")
    @Mapping(target = "accountId", source = "draft.accountId")
    @Mapping(target = "productId", source = "draft.productId")
    @Mapping(target = "quantity", source = "draft.quantity")
    @Mapping(target = "unitPrice", source = "draft.unitPrice")
    @Mapping(target = "shippingFee", source = "draft.shippingFee")
    @Mapping(target = "sagaStepFail", source = "draft.sagaStepFail")
    @Mapping(target = "error", source = "draft.error")
    OrderBatchDraftJpaEntity toNewDraftEntity(Long batchId, OffsetDateTime now, OrderBatchDraft draft);

    /**
     * PENDING order created by approval, same shape as the normal checkout flow.
     */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "customerId", source = "draft.accountId")
    @Mapping(target = "status", constant = "PENDING")
    @Mapping(target = "shippingFee", source = "draft.shippingFee")
    @Mapping(target = "totalAmount",
            expression = "java((long) draft.quantity() * draft.unitPrice() + draft.shippingFee())")
    @Mapping(target = "createdAt", source = "now")
    @Mapping(target = "updatedAt", source = "now")
    @Mapping(target = "batchId", source = "batchId")
    @Mapping(target = "sagaStepFail", source = "draft.sagaStepFail")
    @Mapping(target = "error", ignore = true)
    OrderJpaEntity toPendedOrder(Long batchId, OrderBatchDraft draft, LocalDateTime now);

    /**
     * Single item of the batch order.
     */
    @Mapping(target = "id", ignore = true)
    @Mapping(target = "orderId", source = "orderId")
    @Mapping(target = "productId", source = "draft.productId")
    @Mapping(target = "quantity", source = "draft.quantity")
    @Mapping(target = "unitPrice", source = "draft.unitPrice")
    OrderItemJpaEntity toOrderItem(Long orderId, OrderBatchDraft draft);

    /* text[] <-> SagaStepFail ------------------------------------------------ */

    default List<SagaStepFail> toSagaStepFail(String[] names) {
        return SagaStepFail.fromNames(names);
    }

    default String[] toSagaStepFailNames(List<SagaStepFail> steps) {
        return SagaStepFail.toNames(steps);
    }
}
