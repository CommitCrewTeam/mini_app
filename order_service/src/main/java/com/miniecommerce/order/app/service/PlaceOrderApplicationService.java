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
import com.miniecommerce.order.app.port.inbound.ExecuteOrderAfterCreationUseCase;
import com.miniecommerce.order.app.port.outbound.messaging.PublishOrderEventPort;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.MoneyValue;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import com.miniecommerce.order.domain.OrderFlowKeys;
import com.miniecommerce.order.domain.OrderStatus;
import com.miniecommerce.order.domain.OrderFlowPojo.ReserveStockCommand;
import com.miniecommerce.order.domain.PlaceOrderDomainService;

import java.time.Duration;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Service
public class PlaceOrderApplicationService implements CreateOrderUseCase, ExecuteOrderAfterCreationUseCase {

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
                    @FlowNext(step = "order.order_placed.command.notification", via = FlowTransport.OUTBOX_KAFKA)
            })
    public Mono<OrderAggregateRoot> placeOrder(CreateOrderCommand command) {
        if (command.customerId() == null || command.customerId() <= 0) {
            throw new AppException(ErrorCode.BAD_REQUEST, "accountId must be a positive auth account ID");
        }
        if (command.items() == null || command.items().isEmpty()) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Order must contain items");
        }

        // One order per Idempotency-Key. Replays resume PENDING work using the same inventory key;
        // later states are returned without restarting payment. Unique indexes and guarded state
        // transitions arbitrate simultaneous requests.
        String idempotencyKey = normalizeKey(command.idempotencyKey());
        if (idempotencyKey != null) {
            return orderPersistence
                    .findByIdempotencyKey(idempotencyKey)
                    .flatMap(
                            existing ->
                                    samePayload(existing, command)
                                            ? continuePlaceOrderAfterCreation(existing)
                                            : Mono.<OrderAggregateRoot>error(
                                            new AppException(
                                                    ErrorCode.CONFLICT,
                                                    "Idempotency key already used with a different order")))
                    .switchIfEmpty(Mono.defer(() -> createOrder(command, idempotencyKey)));
        }
        return createOrder(command, null);
    }

    private Mono<OrderAggregateRoot> createOrder(CreateOrderCommand command, String idempotencyKey) {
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

        // 1) Commit orders + order_items + order.placed outbox locally.
        // 2) Only after commit, call inventory over HTTP. No database transaction is held during HTTP.
        // 3) On RESERVED, create the payment command; on REJECTED, cancel the order.
        return orderPersistence
                .save(order, idempotencyKey)
                .flatMap(
                        saved -> {
                            if (!samePayload(saved, command)) {
                                return Mono.error(new AppException(ErrorCode.CONFLICT,
                                        "Idempotency key already used with a different order"));
                            }
                            return publishOrderEventPort
                                        .publishOrderCreated(OrderPlacedMapper.toOrderPlaced(saved))
                                        .thenReturn(saved);
                        })
                .as(transactions::transactional)
                .flatMap(this::continuePlaceOrderAfterCreation);
    }

    /**
     * Continues {@code place_order} after the order row is already created: reserve stock over HTTP,
     * then create the payment command or cancel the order. Shared with the manual batch execute flow.
     */
    public Mono<OrderAggregateRoot> continuePlaceOrderAfterCreation(OrderAggregateRoot order) {
        if (order.getStatus() != OrderStatus.PENDING) return Mono.just(order);
        return reserveStock(toReserveStockCommand(order))
                .flatMap(status -> applyReservation(order, status))
                // A timeout does not prove Inventory rolled back. Preserve PENDING so replay can
                // resolve the same reservation and publish the payment command exactly once.
                .onErrorResume(error -> orderPersistence.updateError(order.getId(), error.getMessage())
                        .onErrorResume(saveError -> Mono.empty())
                        .then(Mono.error(error)));
    }

    @Override
    public Mono<OrderAggregateRoot> execute(Long orderId) {
        if (orderId == null || orderId <= 0) {
            return Mono.error(new AppException(ErrorCode.BAD_REQUEST, "orderId must be positive"));
        }
        return orderPersistence.findById(orderId)
                .switchIfEmpty(Mono.error(new AppException(ErrorCode.NOT_FOUND, "Order not found")))
                .flatMap(this::continuePlaceOrderAfterCreation);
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
        // Deterministic message id: inventory dedups on the order id and the payload fingerprint,
        // so a retried reservation must send the same key, not a fresh UUID.
        return new ReserveStockCommand(
                OrderFlowKeys.stockReservation(order.getId()), order.getId(), 1, items,
                order.getSagaStepFail());
    }

    /**
     * A replay of the same key is only valid for the same order payload.
     */
    private boolean samePayload(OrderAggregateRoot existing, CreateOrderCommand command) {
        boolean sameCustomer = Objects.equals(existing.getCustomerId(), command.customerId());
        boolean sameShipping = existing.getShippingFee().getAmount() == command.shippingFee();
        boolean sameSaga = Objects.equals(existing.getSagaStepFail(), command.sagaStepFail());
        return sameCustomer && sameShipping && sameSaga && sameItems(existing, command);
    }

    /**
     * Same items in the same order, including quantity and unit price.
     */
    private boolean sameItems(OrderAggregateRoot existing, CreateOrderCommand command) {
        if (existing.getItems().size() != command.items().size()) {
            return false;
        }
        for (int i = 0; i < command.items().size(); i++) {
            var aggregateItem = existing.getItems().get(i);
            var requestItem = command.items().get(i);
            if (!Objects.equals(aggregateItem.getProductId(), requestItem.productId())
                    || aggregateItem.getQuantity() != requestItem.quantity()
                    || aggregateItem.getUnitPrice().getAmount() != requestItem.unitPrice()) {
                return false;
            }
        }
        return true;
    }

    private static String normalizeKey(String key) {
        if (key == null) {
            return null;
        }
        String trimmed = key.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 64) {
            throw new AppException(ErrorCode.BAD_REQUEST, "Idempotency-Key must be at most 64 characters");
        }
        return trimmed;
    }
}
