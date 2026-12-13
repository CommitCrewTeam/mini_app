package com.miniecommerce.order.domain;

import com.miniecommerce.common.domain.SagaStepFail;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Read models for the order list screen.
 */
public final class OrderPojo {
    private OrderPojo() {
    }

    /**
     * One row of the order list, including its (single or batch) items.
     */
    public record OrderListItem(
            Long id,
            Long customerId,
            OrderStatus status,
            long shippingFee,
            long totalAmount,
            String error,
            Long batchId,
            List<Item> items,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<SagaStepFail> sagaStepFail) {
    }

    public record Item(String productId,
            int quantity,
            long unitPrice) {
    }

    public record OrderPage(
            List<OrderListItem> content,
            int page,
            int size,
            long totalElements,
            int totalPages) {

        public static OrderPage of(List<OrderListItem> content, int page, int size,
                                   long totalElements) {
            int totalPages = (int) Math.ceil((double) totalElements / size);
            return new OrderPage(content, page, size, totalElements, totalPages);
        }
    }
}
