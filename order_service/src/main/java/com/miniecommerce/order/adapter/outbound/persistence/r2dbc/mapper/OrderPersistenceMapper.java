package com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderEntity;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderItemEntity;
import com.miniecommerce.order.domain.MoneyValue;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.OrderItem;
import com.miniecommerce.order.domain.OrderPojo;
import com.miniecommerce.order.domain.OrderStatus;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.mapstruct.Mapper;

@Mapper(componentModel = "spring")
public interface OrderPersistenceMapper {
    default OrderEntity toEntity(OrderAggregateRoot order, String idempotencyKey) {
        return new OrderEntity(order.getId(), order.getCustomerId(), order.getStatus().name(),
                order.getShippingFee().getAmount(), order.totalAmount().getAmount(),
                LocalDateTime.ofInstant(order.getCreatedAt(), ZoneOffset.UTC),
                LocalDateTime.ofInstant(order.getUpdatedAt(), ZoneOffset.UTC),
                SagaStepFail.toNames(order.getSagaStepFail()), order.getError(), null, idempotencyKey);
    }

    default OrderItemEntity toEntity(Long orderId, OrderItem item) {
        return new OrderItemEntity(null, orderId, item.getProductId(), item.getQuantity(),
                item.getUnitPrice().getAmount());
    }

    default OrderItem toDomain(OrderItemEntity item) {
        return OrderItem.rehydrate(item.productId(), item.quantity(), MoneyValue.of(item.unitPrice()));
    }

    default OrderAggregateRoot toDomain(OrderEntity order, List<OrderItem> items) {
        return OrderAggregateRoot.rehydrate(order.id(), order.customerId(),
                MoneyValue.of(order.shippingFee()), OrderStatus.valueOf(order.status()), items,
                order.createdAt().toInstant(ZoneOffset.UTC), order.updatedAt().toInstant(ZoneOffset.UTC),
                SagaStepFail.fromNames(order.sagaStepFail()), order.error());
    }

    default OrderPojo.OrderListItem toListItem(
            OrderEntity order, List<OrderItemEntity> itemRows) {
        List<OrderPojo.Item> items = itemRows.stream()
                .map(item -> new OrderPojo.Item(
                        item.productId(), item.quantity(), item.unitPrice()))
                .toList();
        return new OrderPojo.OrderListItem(
                order.id(), order.customerId(), OrderStatus.valueOf(order.status()),
                order.shippingFee(), order.totalAmount(), order.error(), order.batchId(),
                items, order.createdAt(), order.updatedAt(),
                SagaStepFail.fromNames(order.sagaStepFail()));
    }
}
