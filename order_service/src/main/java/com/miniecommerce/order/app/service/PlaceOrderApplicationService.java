package com.miniecommerce.order.app.service;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.order.app.command.CreateOrderCommand;
import com.miniecommerce.order.app.port.inbound.CreateOrderUseCase;
import com.miniecommerce.order.app.port.outbound.messaging.PublishOrderEventPort;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.event.OrderPlacedEvent;
import com.miniecommerce.order.domain.MoneyValue;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.PlaceOrderDomainService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
public class PlaceOrderApplicationService implements CreateOrderUseCase {

    private final OrderPersistencePort orderPersistence;
    private final PublishOrderEventPort publishOrderEventPort;
    private final PlaceOrderDomainService placeOrderDomainService;

    public PlaceOrderApplicationService(OrderPersistencePort orderPersistence,
                                        PublishOrderEventPort publishOrderEventPort,
                                        PlaceOrderDomainService placeOrderDomainService) {
        this.orderPersistence = orderPersistence;
        this.publishOrderEventPort = publishOrderEventPort;
        this.placeOrderDomainService = placeOrderDomainService;
    }

    @Override
    @Transactional
    @FlowStep(
            flow = "place-order",
            id = "order.create",
            next = {
                @FlowNext(step = "inventory.reserve", via = FlowTransport.OUTBOX_KAFKA),
                @FlowNext(step = "notification.order-placed", via = FlowTransport.OUTBOX_KAFKA)
            })
    public reactor.core.publisher.Mono<OrderAggregateRoot> placeOrder(CreateOrderCommand command) {
        try { UUID.fromString(command.customerId()); }
        catch (RuntimeException error) { throw new AppException(ErrorCode.BAD_REQUEST, "accountId must be an auth account UUID"); }
        if (command.items() == null || command.items().isEmpty())
            throw new AppException(ErrorCode.BAD_REQUEST, "Order must contain items");
        OrderAggregateRoot order = OrderAggregateRoot.create(
                command.customerId(), MoneyValue.of(command.shippingFee()));
        command.items().forEach(item ->
                order.addItem(item.productId(), item.quantity(), MoneyValue.of(item.unitPrice())));


        if (order.totalAmount().getAmount() <= 0)
            throw new AppException(ErrorCode.BAD_REQUEST, "Payment amount must be positive");
        return orderPersistence.save(order).flatMap(saved ->
                publishOrderEventPort.publishOrderCreated(toOrderPlacedEvent(saved)).thenReturn(saved));
    }

    private OrderPlacedEvent toOrderPlacedEvent(OrderAggregateRoot order) {
        List<OrderPlacedEvent.Item> items = order.getItems().stream()
                .map(item -> new OrderPlacedEvent.Item(
                        item.getProductId(), item.getQuantity(), item.getUnitPrice().getAmount()))
                .toList();
        return new OrderPlacedEvent(
                UUID.randomUUID().toString(),
                order.getId(),
                order.getCustomerId(),
                items,
                order.getShippingFee().getAmount(),
                order.totalAmount().getAmount(),
                order.getStatus(),
                order.getCreatedAt());
    }
}
