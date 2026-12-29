package com.miniecommerce.order.app.service;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.order.adapter.outbound.client.InventoryClient;
import com.miniecommerce.order.adapter.outbound.client.dto.StockReservationResponse;
import com.miniecommerce.order.app.command.CreateOrderCommand;
import com.miniecommerce.order.app.port.outbound.messaging.PublishOrderEventPort;
import com.miniecommerce.order.app.port.outbound.persistence.OrderPersistencePort;
import com.miniecommerce.order.domain.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PlaceOrderRecoveryTest {
    private final OrderPersistencePort repository = mock(OrderPersistencePort.class);
    private final InventoryClient inventory = mock(InventoryClient.class);
    private final OrderPaymentTrackingService payment = mock(OrderPaymentTrackingService.class);
    private final PublishOrderEventPort events = mock(PublishOrderEventPort.class);
    private final TransactionalOperator transactions = mock(TransactionalOperator.class);
    private PlaceOrderApplicationService service;

    @BeforeEach
    void setUp() {
        when(transactions.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service = new PlaceOrderApplicationService(repository, events, mock(PlaceOrderDomainService.class),
                inventory, payment, transactions);
    }

    @Test
    void unknownReservationOutcomeDoesNotCancelOrder() {
        when(inventory.reserveStock(any())).thenThrow(new IllegalStateException("connection lost after commit"));
        when(repository.updateError(eq(1L), anyString())).thenReturn(Mono.just(1L));
        assertThrows(AppException.class, () -> service.continuePlaceOrderAfterCreation(order(OrderStatus.PENDING)).block());
        verifyNoInteractions(payment);
        verify(repository).updateError(eq(1L), contains("connection lost"));
    }

    @Test
    void sameKeyReplayResumesPendingOrder() {
        var pending = order(OrderStatus.PENDING);
        when(repository.findByIdempotencyKey("key")).thenReturn(Mono.just(pending));
        when(inventory.reserveStock(any())).thenReturn(new StockReservationResponse("RESERVED"));
        when(payment.createPaymentAfterStockReservation(1L)).thenReturn(Mono.empty());
        when(repository.findById(1L)).thenReturn(Mono.just(order(OrderStatus.PAYMENT_PROCESSING)));
        var result = service.placeOrder(command(1)).block();
        assertEquals(OrderStatus.PAYMENT_PROCESSING, result.getStatus());
        verify(repository, never()).save(any(), any());
        verifyNoInteractions(events);
    }

    @Test
    void terminalOrderIsNeverReservedAgain() {
        var paid = order(OrderStatus.PAYMENT_PROCESSED);
        assertSame(paid, service.continuePlaceOrderAfterCreation(paid).block());
        verifyNoInteractions(inventory, payment);
    }

    @Test
    void concurrentSameKeyDifferentPayloadIsRejectedBeforePublishing() {
        when(repository.findByIdempotencyKey("key")).thenReturn(Mono.empty());
        when(repository.save(any(), eq("key"))).thenReturn(Mono.just(order(OrderStatus.PENDING)));
        assertThrows(AppException.class, () -> service.placeOrder(command(2)).block());
        verifyNoInteractions(events, inventory, payment);
    }

    private CreateOrderCommand command(int quantity) {
        return new CreateOrderCommand(7L, 0, List.of(new CreateOrderCommand.Item("1", quantity, 500)), List.of(), "key");
    }

    private OrderAggregateRoot order(OrderStatus status) {
        return OrderAggregateRoot.rehydrate(1L, 7L, MoneyValue.ZERO, status,
                List.of(OrderItem.rehydrate("1", 1, MoneyValue.of(500))), Instant.now(), Instant.now(), List.of(), null);
    }
}
