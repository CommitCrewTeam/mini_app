package com.miniecommerce.order.app.service;

import com.miniecommerce.common.domain.SagaStepFail;

import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.order.adapter.outbound.client.InventoryClient;
import com.miniecommerce.order.adapter.outbound.client.dto.StockReservationResponse;
import com.miniecommerce.order.app.command.CreateOrderCommand;
import com.miniecommerce.order.app.port.inbound.CreateOrderUseCase;
import com.miniecommerce.order.app.port.outbound.messaging.PublishOrderEventPort;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.MoneyValue;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.OrderFlowPojo.ReserveStockCommand;
import com.miniecommerce.order.domain.PlaceOrderDomainService;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
public class PlaceOrderApplicationService implements CreateOrderUseCase {

  private static final String RESERVED = "RESERVED";
  private static final String REJECTED = "REJECTED";

  private final OrderPersistencePort orderPersistence;
  private final PublishOrderEventPort publishOrderEventPort;
  private final PlaceOrderDomainService placeOrderDomainService;
  private final InventoryClient inventoryClient;
  private final OrderPaymentTrackingService paymentTracking;
  private final TransactionalOperator transactions;

  public PlaceOrderApplicationService(
      OrderPersistencePort orderPersistence,
      PublishOrderEventPort publishOrderEventPort,
      PlaceOrderDomainService placeOrderDomainService,
      InventoryClient inventoryClient,
      OrderPaymentTrackingService paymentTracking,
      TransactionalOperator transactions) {
    this.orderPersistence = orderPersistence;
    this.publishOrderEventPort = publishOrderEventPort;
    this.placeOrderDomainService = placeOrderDomainService;
    this.inventoryClient = inventoryClient;
    this.paymentTracking = paymentTracking;
    this.transactions = transactions;
  }

  @Override
  @FlowStep(
      flow = "place_order",
      id = "order.create",
      next = {
        // Stock is reserved synchronously by inventory_service before the client gets a result.
        @FlowNext(step = "inventory.reserve", via = FlowTransport.HTTP),
        @FlowNext(step = "notification.order_placed.command", via = FlowTransport.OUTBOX_KAFKA)
      })
  public Mono<OrderAggregateRoot> placeOrder(CreateOrderCommand command) {
    if (command.customerId() == null || command.customerId() <= 0) {
      throw new AppException(ErrorCode.BAD_REQUEST, "accountId must be a positive auth account ID");
    }
    if (command.items() == null || command.items().isEmpty()) {
      throw new AppException(ErrorCode.BAD_REQUEST, "Order must contain items");
    }
    OrderAggregateRoot order =
        OrderAggregateRoot.create(command.customerId(), MoneyValue.of(command.shippingFee()), command.sagaStepFail());
    command
        .items()
        .forEach(
            item ->
                order.addItem(item.productId(), item.quantity(), MoneyValue.of(item.unitPrice())));

    if (order.totalAmount().getAmount() <= 0) {
      throw new AppException(ErrorCode.BAD_REQUEST, "Payment amount must be positive");
    }

    ReserveStockCommand reservation = toReserveStockCommand(order);

    // 1) Commit orders + order_items + order.placed outbox locally.
    // 2) Only after commit, call inventory over HTTP. No database transaction is held during HTTP.
    // 3) On RESERVED, create the payment command; on REJECTED, cancel the order.
    return orderPersistence
        .save(order)
        .flatMap(
            saved ->
                publishOrderEventPort
                    .publishOrderCreated(OrderPlacedEventMapper.toOrderPlacedEvent(saved))
                    .thenReturn(saved))
        .as(transactions::transactional)
        .flatMap(saved -> continuePlaceOrderAfterCreation(saved, reservation));
  }

  /**
   * Continues {@code place_order} after the order row is already created: reserve stock over HTTP,
   * then create the payment command or cancel the order. Shared with the manual batch execute flow.
   */
  public Mono<OrderAggregateRoot> continuePlaceOrderAfterCreation(OrderAggregateRoot order) {
    return continuePlaceOrderAfterCreation(order, toReserveStockCommand(order));
  }

  private Mono<OrderAggregateRoot> continuePlaceOrderAfterCreation(
      OrderAggregateRoot order, ReserveStockCommand reservation) {
    return reserveStock(new ReserveStockCommand(
            reservation.messageId(), order.getId(), reservation.schemaVersion(), reservation.items(), order.getSagaStepFail()))
        .flatMap(status -> applyReservation(order, status))
        .onErrorResume(error -> paymentTracking.failOpenOrder(order.getId(), error.getMessage())
            .onErrorResume(saveError -> Mono.empty())
            .then(Mono.error(error)));
  }

  private Mono<String> reserveStock(ReserveStockCommand command) {
    return Mono.fromCallable(() -> inventoryClient.reserveStock(command))
        .subscribeOn(Schedulers.boundedElastic())
        .timeout(Duration.ofSeconds(5))
        .onErrorMap(
            error ->
                error instanceof AppException
                    ? error
                    : new AppException(
                        ErrorCode.BAD_GATEWAY, "Cannot reserve stock: " + error.getMessage(), error))
        .map(StockReservationResponse::status);
  }

  private Mono<OrderAggregateRoot> applyReservation(OrderAggregateRoot order, String status) {
    if (RESERVED.equals(status)) {
      return paymentTracking
          .createPaymentAfterStockReservation(order.getId())
          .then(orderPersistence.findById(order.getId()));
    }
    if (REJECTED.equals(status)) {
      return paymentTracking
          .cancelOrderAfterStockRejection(order.getId())
          .then(orderPersistence.findById(order.getId()));
    }
    return Mono.error(
        new AppException(
            ErrorCode.BAD_GATEWAY, "Unexpected stock reservation status: " + status));
  }

  private ReserveStockCommand toReserveStockCommand(OrderAggregateRoot order) {
    List<ReserveStockCommand.Item> items =
        order.getItems().stream()
            .map(
                item -> {
                  long phoneId;
                  try {
                    phoneId = Long.parseLong(item.getProductId());
                  } catch (NumberFormatException e) {
                    throw new AppException(
                        ErrorCode.BAD_REQUEST, "productId must be a numeric inventory phone ID");
                  }
                  if (phoneId <= 0 || item.getQuantity() <= 0) {
                    throw new AppException(ErrorCode.BAD_REQUEST, "Invalid stock item");
                  }
                  return new ReserveStockCommand.Item(phoneId, item.getQuantity());
                })
            .toList();
    return new ReserveStockCommand(UUID.randomUUID().toString(), order.getId(), 1, items, order.getSagaStepFail());
  }
}
