package com.miniecommerce.order.app.service;

import com.miniecommerce.common.domain.SagaStepFail;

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
  private static final int ERROR_LIMIT = 1000;
  private static final List<OrderStatus> OPEN_STATUSES =
      List.of(OrderStatus.PENDING, OrderStatus.AWAITING_PAYMENT, OrderStatus.PAYMENT_PROCESSING);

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
              step = "order.create_payment.command.payment_order",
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
                                    "VND", order.getSagaStepFail()))
                                .then(updateOrderPaymentStatus(orderId))))
        .then()
        .as(transactions::transactional);
  }

  @FlowStep(flow = "place_order", id = "order.reject_stock")
  public Mono<Void> cancelOrderAfterStockRejection(Long orderId) {
    return orders.findById(orderId)
        .switchIfEmpty(Mono.error(new IllegalArgumentException("Order not found: " + orderId)))
        .flatMap(order -> orders.updateStatusAndErrorIfIn(
            orderId, OrderStatus.CANCELLED, "Stock reservation rejected", List.of(OrderStatus.PENDING)))
        .then()
        .as(transactions::transactional);
  }

  /**
   * Closes an order that is still in progress when a saga step fails before a terminal status.
   * Inventory reserve and payment-command failures use this. The original error is rethrown by
   * the caller after the row is updated.
   */
  public Mono<Void> failOpenOrder(Long orderId, String error) {
    return orders.updateStatusAndErrorIfIn(orderId, OrderStatus.CANCELLED, limit(error), OPEN_STATUSES)
        .then();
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
    List<OrderStatus> from = List.of(OrderStatus.PAYMENT_PROCESSING, OrderStatus.AWAITING_PAYMENT);
    // AWAITING_PAYMENT is accepted for orders created before this listener existed.
    if (result.paid()) {
      return orders.updateStatusIfIn(result.orderId(), next, from).then();
    }
    return orders.updateStatusAndErrorIfIn(result.orderId(), next, paymentFailure(result), from).then();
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
        .then(paid ? orders.clearError(orderId).then() : Mono.empty())
        .onErrorResume(error -> orders.updateError(orderId, limit(error.getMessage()))
            .onErrorResume(saveError -> Mono.empty())
            .then(Mono.error(error)))
        .then();
  }

  private static String paymentFailure(OrderPaymentResult result) {
    String state = result.sagaState();
    if (state == null || state.isBlank()) {
      return "Payment failed";
    }
    return limit("Payment failed: " + state);
  }

  private static String limit(String error) {
    if (error == null || error.isBlank()) {
      return "Saga step failed";
    }
    return error.length() <= ERROR_LIMIT ? error : error.substring(0, ERROR_LIMIT);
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
