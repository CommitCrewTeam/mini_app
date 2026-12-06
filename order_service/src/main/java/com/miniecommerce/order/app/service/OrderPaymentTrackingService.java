package com.miniecommerce.order.app.service;

import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.order.domain.OrderFlowPojo.PaymentCommand;
import com.miniecommerce.order.domain.OrderFlowPojo.PaymentView;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.adapter.outbound.client.PaymentOrderClient;
import com.miniecommerce.order.app.port.outbound.messaging.PublishPaymentCommandPort;
import com.miniecommerce.order.domain.OrderStatus;
import java.util.UUID;
import java.time.Duration;
import reactor.core.scheduler.Schedulers;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Service
public class OrderPaymentTrackingService {
  private final OrderPersistencePort orders;
  private final PaymentOrderClient paymentOrderClient;
  private final PublishPaymentCommandPort paymentCommands;

  public OrderPaymentTrackingService(
      OrderPersistencePort orders, PaymentOrderClient paymentOrderClient,
      PublishPaymentCommandPort paymentCommands) {
    this.orders = orders;
    this.paymentOrderClient = paymentOrderClient;
    this.paymentCommands = paymentCommands;
  }

  @FlowStep(
      flow = "place-order",
      id = "order.prepare-payment",
      next = @FlowNext(step = "payment_order.create_payment.command", via = FlowTransport.OUTBOX_KAFKA))
  @Transactional(propagation = Propagation.MANDATORY)
  public Mono<Void> createPaymentAfterStockReservation(String orderId) {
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
                                    UUID.fromString(order.getCustomerId()),
                                    order.totalAmount().getAmount(),
                                    "VND"))
                                .then(updateOrderPaymentStatus(orderId))))
        .then();
  }

  @FlowStep(flow = "place-order", id = "order.reject-stock")
  @Transactional(propagation = Propagation.MANDATORY)
  public Mono<Void> cancelOrderAfterStockRejection(String orderId) {
    return orders.findById(orderId)
        .switchIfEmpty(Mono.error(new IllegalArgumentException("Order not found: " + orderId)))
        .flatMap(order -> orders.updateStatusIfIn(orderId, OrderStatus.CANCELLED, List.of(OrderStatus.PENDING)))
        .then();
  }

  private Mono<Void> updateOrderPaymentStatus(String orderId) {
    return orders.updateStatusIfIn(orderId, OrderStatus.PAYMENT_PROCESSING,
            List.of(OrderStatus.AWAITING_PAYMENT))
        .then();
  }

  @FlowStep(
      flow = "place-order",
      id = "order.find-payment",
      next = @FlowNext(step = "payment-order.find", via = FlowTransport.HTTP))
  public Mono<PaymentView> findPaymentByOrderId(String orderId) {
    return Mono.fromCallable(() -> paymentOrderClient.findPaymentByOrderId(orderId))
        .subscribeOn(Schedulers.boundedElastic())
        .timeout(Duration.ofSeconds(5));
  }
}
