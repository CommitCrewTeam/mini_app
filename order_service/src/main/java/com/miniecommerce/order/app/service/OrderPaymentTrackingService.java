package com.miniecommerce.order.app.service;

import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.order.domain.OrderFlowPojo.PaymentCommand;
import com.miniecommerce.order.domain.OrderFlowPojo.PaymentView;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.adapter.outbound.client.InventoryClient;
import com.miniecommerce.order.adapter.outbound.client.PaymentOrderClient;
import com.miniecommerce.order.adapter.outbound.client.dto.StockReservationResponse;
import com.miniecommerce.order.app.port.outbound.messaging.PublishPaymentCommandPort;
import com.miniecommerce.order.domain.OrderStatus;
import com.miniecommerce.order.domain.event.OrderPaymentResult;
import java.time.Duration;
import reactor.core.scheduler.Schedulers;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Service
public class OrderPaymentTrackingService {
  private static final Duration INVENTORY_TIMEOUT = Duration.ofSeconds(5);

  private final OrderPersistencePort orders;
  private final PaymentOrderClient paymentOrderClient;
  private final PublishPaymentCommandPort paymentCommands;
  private final InventoryClient inventoryClient;
  private final TransactionalOperator transactions;

  public OrderPaymentTrackingService(
      OrderPersistencePort orders, PaymentOrderClient paymentOrderClient,
      PublishPaymentCommandPort paymentCommands, InventoryClient inventoryClient,
      TransactionalOperator transactions) {
    this.orders = orders;
    this.paymentOrderClient = paymentOrderClient;
    this.paymentCommands = paymentCommands;
    this.inventoryClient = inventoryClient;
    this.transactions = transactions;
  }

  @FlowStep(
      flow = "place_order",
      id = "order.prepare_payment",
      next =
          @FlowNext(
              step = "payment_order.create_payment.command",
              via = FlowTransport.OUTBOX_KAFKA))
  public Mono<Void> createPaymentAfterStockReservation(Long orderId) {
    return orders
        .findById(orderId)
        .switchIfEmpty(Mono.error(new IllegalArgumentException("Order not found: " + orderId)))
        .flatMap(
            order ->
                orders.updateStatusIfIn(orderId, OrderStatus.AWAITING_PAYMENT,
                    List.of(OrderStatus.PENDING, OrderStatus.AWAITING_PAYMENT))
                    // The status guard also handles duplicate reservations with different message IDs.
                    .filter(updated -> updated > 0)
                    .flatMap(
                        updated ->
                            paymentCommands.publish(
                                new PaymentCommand(
                                    order.getId(),
                                    order.getCustomerId(),
                                    order.totalAmount().getAmount(),
                                    "VND"))
                                .then(updateOrderPaymentStatus(orderId))))
        .then()
        .as(transactions::transactional);
  }

  @FlowStep(flow = "place_order", id = "order.reject_stock")
  public Mono<Void> cancelOrderAfterStockRejection(Long orderId) {
    return orders.findById(orderId)
        .switchIfEmpty(Mono.error(new IllegalArgumentException("Order not found: " + orderId)))
        .flatMap(order -> orders.updateStatusIfIn(orderId, OrderStatus.CANCELLED, List.of(OrderStatus.PENDING)))
        .then()
        .as(transactions::transactional);
  }

  private Mono<Void> updateOrderPaymentStatus(Long orderId) {
    return orders.updateStatusIfIn(orderId, OrderStatus.PAYMENT_PROCESSING,
            List.of(OrderStatus.AWAITING_PAYMENT))
        .then();
  }

  /**
   * Closes the order saga after payment_order_service emits the final result.
   *
   * <p>Only a terminal payment result reaches this method. The status update is guarded, so a
   * duplicate Kafka delivery does not move an already finished order again.
   */
  @FlowStep(
      flow = "place_order",
      id = "order.apply_payment_result",
      next = @FlowNext(step = "order.settle_stock", via = FlowTransport.LOCAL))
  public Mono<Void> applyPaymentResult(OrderPaymentResult result) {
    OrderStatus next = result.paid() ? OrderStatus.CONFIRMED : OrderStatus.CANCELLED;
    // AWAITING_PAYMENT is accepted for orders created before this listener existed.
    return orders.updateStatusIfIn(
            result.orderId(),
            next,
            List.of(OrderStatus.PAYMENT_PROCESSING, OrderStatus.AWAITING_PAYMENT))
        .then();
  }

  /**
   * Keeps or returns the stock reservation according to the payment result.
   *
   * <p>This runs outside the local database transaction because it is a remote HTTP call. The
   * inventory endpoints are idempotent, so redelivering the Kafka message is safe.
   */
  @FlowStep(
      flow = "place_order",
      id = "order.settle_stock",
      next = {
        @FlowNext(
            step = "inventory.commit_reservation",
            via = FlowTransport.HTTP,
            when = "payment SUCCEEDED"),
        @FlowNext(
            step = "inventory.release_reservation",
            via = FlowTransport.HTTP,
            when = "payment FAILED")
      })
  public Mono<Void> settleStockReservation(Long orderId, boolean paid) {
    return Mono.fromCallable(
            () -> paid
                ? inventoryClient.commitStock(orderId)
                : inventoryClient.releaseStock(orderId))
        .subscribeOn(Schedulers.boundedElastic())
        .timeout(INVENTORY_TIMEOUT)
        .flatMap(response -> checkSettlement(orderId, paid, response))
        .then();
  }

  private Mono<Void> checkSettlement(
      Long orderId, boolean paid, StockReservationResponse response) {
    String status = response == null ? null : response.status();
    boolean accepted =
        paid
            ? "COMMITTED".equals(status)
            // REJECTED means nothing was deducted, so there is nothing to return.
            : "RELEASED".equals(status) || "REJECTED".equals(status);
    if (!accepted) {
      return Mono.error(
          new IllegalStateException(
              "Unexpected stock settlement status for " + orderId + ": " + status));
    }
    return Mono.empty();
  }

  @FlowStep(
      flow = "place_order",
      id = "order.find_payment",
      next = @FlowNext(step = "payment_order.find", via = FlowTransport.HTTP))
  public Mono<PaymentView> findPaymentByOrderId(Long orderId) {
    return Mono.fromCallable(() -> paymentOrderClient.findPaymentByOrderId(orderId))
        .subscribeOn(Schedulers.boundedElastic())
        .timeout(Duration.ofSeconds(5));
  }
}
