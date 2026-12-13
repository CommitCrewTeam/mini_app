package com.miniecommerce.paymentorder.adapter.inbound.messaging;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentorder.domain.event.PaymentWorkerExecuted;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.*;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.*;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

class PaymentWorkerReplyListenerTest {
    final PaymentOrderRepositoryPort payments = mock(PaymentOrderRepositoryPort.class);
    final ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
    final ReactiveTransaction tx = mock(ReactiveTransaction.class);
    PaymentWorkerReplyListener listener;

    @BeforeEach
    void setup() {
        when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
        when(manager.commit(tx)).thenReturn(Mono.empty());
        when(manager.rollback(tx)).thenReturn(Mono.empty());
        listener = new PaymentWorkerReplyListener(new ObjectMapper(), payments, TransactionalOperator.create(manager));
    }

    void handle() throws Exception {
        listener.handle("{\"paymentOrderId\":1,\"paymentWorkerSagaVersion\":1,\"paymentWorkerSagaState\":\"SUCCEEDED\","
                + "\"ledgerHoldId\":\"hold-1\",\"ledgerTxnId\":\"ledger-1\"}");
    }

    @Test
    void replyUpdatesPaymentOrderAndCommitsTransaction() throws Exception {
        when(payments.findByOrderId(1L)).thenReturn(Mono.just(new PaymentOrderRecord(
                new PaymentCommand(1L, 2L, 100, "VND"), PaymentStatus.PENDING, null, null, 0, null)));
        when(payments.applyWorkerStatus(new PaymentWorkerExecuted(1L, 1, "SUCCEEDED", "hold-1", "ledger-1")))
                .thenReturn(Mono.empty());
        handle();
        var calls = inOrder(payments, manager);
        calls.verify(payments).findByOrderId(1L);
        calls.verify(payments).applyWorkerStatus(new PaymentWorkerExecuted(1L, 1, "SUCCEEDED", "hold-1", "ledger-1"));
        calls.verify(manager).commit(tx);
    }

    @Test
    void missingOrderRollsBackTransactionSoReplyCanRetry() {
        when(payments.findByOrderId(1L)).thenReturn(Mono.empty());
        assertThrows(IllegalStateException.class, this::handle);
        verify(manager).rollback(tx);
        verify(manager, never()).commit(any());
    }

    @Test
    void invalidReplyRejectsWithoutTouchingPayments() {
        assertThrows(IllegalArgumentException.class, () ->
                listener.handle("{\"paymentOrderId\":1,\"paymentWorkerSagaVersion\":0,\"paymentWorkerSagaState\":\"SUCCEEDED\"}"));
        verifyNoInteractions(payments);
    }
}
