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
import com.miniecommerce.order.app.port.outbound.messaging.PublishShipmentCommandPort;
import com.miniecommerce.order.domain.OrderFlowPojo.ShipmentCommand;
import com.miniecommerce.order.domain.OrderStatus;
import com.miniecommerce.order.domain.event.PaymentOrderResolved;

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
            List.of(OrderStatus.PENDING, OrderStatus.PAYMENT_PROCESSING);

    private final OrderPersistencePort orders;
    private final PaymentOrderClient paymentOrderClient;
    private final PublishPaymentCommandPort paymentCommands;
    private final PublishShipmentCommandPort shipmentCommands;
    private final InventoryClient inventoryClient;
    private final TransactionalOperator transactions;

    public OrderPaymentTrackingService(
            OrderPersistencePort orders, PaymentOrderClient paymentOrderClient,
            PublishPaymentCommandPort paymentCommands, PublishShipmentCommandPort shipmentCommands,
            InventoryClient inventoryClient, TransactionalOperator transactions) {
        this.orders = orders;
        this.paymentOrderClient = paymentOrderClient;
        this.paymentCommands = paymentCommands;
        this.shipmentCommands = shipmentCommands;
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
                                orders.updateStatusIfIn(orderId, OrderStatus.PAYMENT_PROCESSING,
                                                List.of(OrderStatus.PENDING))
                                        // The status guard also handles duplicate reservations with different message IDs.
                                        .filter(updated -> updated > 0)
                                        .flatMap(
                                                updated ->
                                                        paymentCommands.publish(
                                                                new PaymentCommand(
                                                                        order.getId(),
                                                                        order.getCustomerId(),
                                                                        order.totalAmount().getAmount(),
                                                                        "VND", order.getSagaStepFail()))))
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

    /**
     * Closes the order saga after payment_order_service emits the final result.
     *
     * <p>Only a terminal payment result reaches this method. The status update is guarded, so a
     * duplicate Kafka delivery does not move an already finished order again.
     */
    @FlowStep(
            flow = "place_order",
            id = "order.apply_payment_result",
            next = {
                    @FlowNext(step = "order.settle_stock", via = FlowTransport.LOCAL),
                    @FlowNext(
                            step = "order.create_shipment.command.shipping",
                            via = FlowTransport.OUTBOX_KAFKA,
                            when = "payment SUCCEEDED")
            })
    public Mono<Void> applyPaymentResult(PaymentOrderResolved result) {
        List<OrderStatus> from = List.of(OrderStatus.PAYMENT_PROCESSING);
        return switch (result.paymentOrderSagaState()) {
            case PaymentOrderResolved.FAILED -> orders
                    .updatePaymentResultIfIn(result.orderId(), OrderStatus.CANCELLED, "Payment failed",
                            result.paymentOrderSagaState(), from)
                    .then();
            case PaymentOrderResolved.SUCCEEDED ->
                // The status guard also blocks a redelivered payment reply, so the shipment command is written
                // once, in the same local transaction as the PAYMENT_PROCESSED status.
                    orders.findById(result.orderId())
                            .switchIfEmpty(Mono.error(new IllegalArgumentException("Order not found: " + result.orderId())))
                            .flatMap(order -> orders.updatePaymentResultIfIn(result.orderId(), OrderStatus.PAYMENT_PROCESSED,
                                            null, result.paymentOrderSagaState(), from)
                                    .filter(updated -> updated > 0)
                                    .flatMap(updated -> shipmentCommands.publish(
                                            new ShipmentCommand(order.getId(), order.getCustomerId(), null, order.getSagaStepFail())))
                                    .then());
            default ->
                    Mono.error(new IllegalArgumentException("Unknown payment result state: " + result.paymentOrderSagaState()));
        };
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
