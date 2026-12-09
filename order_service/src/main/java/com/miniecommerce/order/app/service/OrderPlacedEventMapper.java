package com.miniecommerce.order.app.service;

import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.event.OrderPlacedEvent;
import com.miniecommerce.order.domain.OrderFlowKeys;
import java.util.List;

/**
 * Builds the {@link OrderPlacedEvent} payload that is written to the outbox.
 *
 * <p>Kept as a shared helper so both the synchronous checkout flow and the polling job emit exactly
 * the same event shape.
 */
public final class OrderPlacedEventMapper {

  private OrderPlacedEventMapper() {}

  public static OrderPlacedEvent toOrderPlacedEvent(OrderAggregateRoot order) {
    List<OrderPlacedEvent.Item> items =
        order.getItems().stream()
            .map(
                item ->
                    new OrderPlacedEvent.Item(
                        item.getProductId(), item.getQuantity(), item.getUnitPrice().getAmount()))
            .toList();
    return new OrderPlacedEvent(
        OrderFlowKeys.orderPlacedEvent(order.getId()),
        order.getId(),
        order.getCustomerId(),
        items,
        order.getShippingFee().getAmount(),
        order.totalAmount().getAmount(),
        order.getStatus(),
        order.getCreatedAt(),
        order.getSagaStepFail());
  }
}
