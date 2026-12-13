package com.miniecommerce.order.domain;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class OrderAggregateRoot {

    private final Long id;
    private final List<SagaStepFail> sagaStepFail;
    private final String error;
    private final Long customerId;
    private final List<OrderItem> items;
    private final MoneyValue shippingFee;
    private final Instant createdAt;
    private OrderStatus status;
    private Instant updatedAt;

    private OrderAggregateRoot(Long id, Long customerId, MoneyValue shippingFee, OrderStatus status,
                               List<OrderItem> items, Instant createdAt, Instant updatedAt,
                               List<SagaStepFail> sagaStepFail, String error) {
        this.id = id;
        this.sagaStepFail = SagaStepFail.normalize(sagaStepFail);
        this.error = error;
        this.customerId = customerId;
        this.shippingFee = shippingFee;
        this.status = status;
        this.items = items;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static OrderAggregateRoot create(Long customerId, MoneyValue shippingFee) {
        return create(customerId, shippingFee, List.of());
    }

    public static OrderAggregateRoot create(Long customerId, MoneyValue shippingFee, List<SagaStepFail> sagaStepFail) {
        if (customerId == null || customerId <= 0) {
            throw new AppException(ErrorCode.BAD_REQUEST, "customerId must be positive");
        }
        if (shippingFee == null) {
            throw new AppException(ErrorCode.BAD_REQUEST, "shippingFee must not be null");
        }
        Instant now = Instant.now();
        return new OrderAggregateRoot(null, customerId, shippingFee,
                OrderStatus.PENDING, new ArrayList<>(), now, now, sagaStepFail, null);
    }

    public static OrderAggregateRoot rehydrate(Long id, Long customerId, MoneyValue shippingFee,
                                               OrderStatus status, List<OrderItem> items,
                                               Instant createdAt, Instant updatedAt,
                                               List<SagaStepFail> sagaStepFail, String error) {
        return new OrderAggregateRoot(id, customerId, shippingFee, status, new ArrayList<>(items),
                createdAt, updatedAt, sagaStepFail, error);
    }

    public void addItem(String productId, int quantity, MoneyValue unitPrice) {
        assertModifiable();
        items.add(new OrderItem(productId, quantity, unitPrice));
        touch();
    }

    public void removeItem(String productId) {
        assertModifiable();
        boolean removed = items.removeIf(item -> item.getProductId().equals(productId));
        if (!removed) {
            throw new AppException(ErrorCode.BAD_REQUEST, "No item with productId " + productId);
        }
        touch();
    }

    public void updateItemQuantity(String productId, int newQuantity) {
        assertModifiable();
        if (newQuantity <= 0) {
            throw new AppException(ErrorCode.BAD_REQUEST,
                    "quantity must be > 0, but was " + newQuantity);
        }
        int index = -1;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).getProductId().equals(productId)) {
                index = i;
                break;
            }
        }
        if (index == -1) {
            throw new AppException(ErrorCode.BAD_REQUEST, "No item with productId " + productId);
        }
        items.set(index, new OrderItem(productId, newQuantity, items.get(index).getUnitPrice()));
        touch();
    }

    public void confirm() {
        if (status != OrderStatus.PENDING) {
            throw new AppException(ErrorCode.CONFLICT,
                    "Order can only be confirmed from PENDING, current=" + status);
        }
        if (items.isEmpty()) {
            throw new AppException(ErrorCode.CONFLICT,
                    "Order must have at least one item to be confirmed");
        }
        status = OrderStatus.PAYMENT_PROCESSED;
        touch();
    }

    public void cancel() {
        if (status == OrderStatus.CANCELLED) {
            throw new AppException(ErrorCode.CONFLICT, "Order is already CANCELLED");
        }
        status = OrderStatus.CANCELLED;
        touch();
    }

    public MoneyValue totalAmount() {
        MoneyValue subtotal = items.stream()
                .map(OrderItem::subtotal)
                .reduce(MoneyValue.ZERO, MoneyValue::add);
        return subtotal.add(shippingFee);
    }

    public MoneyValue getTotalAmount() {
        return totalAmount();
    }

    public boolean hasItems() {
        return !items.isEmpty();
    }

    public List<OrderItem> getItems() {
        return Collections.unmodifiableList(new ArrayList<>(items));
    }

    public List<SagaStepFail> getSagaStepFail() {
        return sagaStepFail;
    }

    public String getError() {
        return error;
    }

    public Long getId() {
        return id;
    }

    public Long getCustomerId() {
        return customerId;
    }

    public MoneyValue getShippingFee() {
        return shippingFee;
    }

    public OrderStatus getStatus() {
        return status;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    private void assertModifiable() {
        if (status != OrderStatus.PENDING) {
            throw new AppException(ErrorCode.CONFLICT,
                    "Order items can only be modified when status is PENDING, current=" + status);
        }
    }

    private void touch() {
        updatedAt = Instant.now();
    }
}