package com.miniecommerce.order.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.order.app.port.outbound.persistence.OrderInboxPort;
import com.miniecommerce.order.app.service.OrderPaymentTrackingService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PaymentOrderResolvedListenerTest {
    @Test
    void stockFailureDoesNotCommitInboxOrPublishShipment() {
        var inbox = mock(OrderInboxPort.class);
        var orders = mock(OrderPaymentTrackingService.class);
        var transactions = mock(TransactionalOperator.class);
        when(orders.settleStockReservation(42L, true)).thenReturn(Mono.error(new IllegalStateException("timeout")));
        var listener = new PaymentOrderResolvedListener(new ObjectMapper(), inbox, orders, transactions);
        assertThrows(IllegalStateException.class, () -> listener.handle(
                "{\"orderId\":42,\"paymentOrderSagaState\":\"SUCCEEDED\"}"));
        verifyNoInteractions(inbox, transactions);
        verify(orders, never()).applyPaymentResult(any());
    }

    @Test
    void successfulSettlementPrecedesLocalTransactionAndDuplicateSkipsBusinessEffect() throws Exception {
        var inbox = mock(OrderInboxPort.class);
        var orders = mock(OrderPaymentTrackingService.class);
        var transactions = mock(TransactionalOperator.class);
        when(transactions.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(orders.settleStockReservation(42L, true)).thenReturn(Mono.empty());
        when(inbox.insertIfAbsent("order.payment_result", 42L)).thenReturn(Mono.just(false));
        var listener = new PaymentOrderResolvedListener(new ObjectMapper(), inbox, orders, transactions);
        listener.handle("{\"orderId\":42,\"paymentOrderSagaState\":\"SUCCEEDED\"}");
        var ordered = inOrder(orders, inbox);
        ordered.verify(orders).settleStockReservation(42L, true);
        ordered.verify(inbox).insertIfAbsent("order.payment_result", 42L);
        verify(orders, never()).applyPaymentResult(any());
    }
}
