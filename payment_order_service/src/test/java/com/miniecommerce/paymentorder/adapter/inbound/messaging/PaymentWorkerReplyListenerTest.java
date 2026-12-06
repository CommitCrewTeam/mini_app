package com.miniecommerce.paymentorder.adapter.inbound.messaging;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentorder.domain.event.PaymentStatusChanged;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.*;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import com.miniecommerce.paymentorder.domain.PaymentOrderRecord;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.*;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
class PaymentWorkerReplyListenerTest {
  final InboxPort inbox = mock(InboxPort.class);
  final PaymentOrderRepositoryPort payments = mock(PaymentOrderRepositoryPort.class);
  final ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
  final ReactiveTransaction tx = mock(ReactiveTransaction.class);
  final UUID eventId = UUID.randomUUID();
  PaymentWorkerReplyListener listener;
  @BeforeEach void setup() {
    when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
    when(manager.commit(tx)).thenReturn(Mono.empty());
    when(manager.rollback(tx)).thenReturn(Mono.empty());
    listener = new PaymentWorkerReplyListener(new ObjectMapper(), inbox, payments, TransactionalOperator.create(manager));
  }
  void handle() throws Exception {
    listener.handle("{\"paymentOrderId\":\"order-1\",\"sagaVersion\":1,\"sagaState\":\"SUCCEEDED\",\"status\":\"SUCCEEDED\",\"ledgerHoldId\":\"hold-1\",\"ledgerTxnId\":\"ledger-1\"}", eventId.toString().getBytes(StandardCharsets.UTF_8));
  }
  @Test void replyUpdatesPaymentOrderAndCommitsInbox() throws Exception {
    when(inbox.insertIfAbsent(anyString(), eq(eventId))).thenReturn(Mono.just(true));
    when(payments.findByOrderId("order-1")).thenReturn(Mono.just(new PaymentOrderRecord(
        new PaymentCommand("order-1", UUID.randomUUID(), 100, "VND"), PaymentStatus.PENDING, null, null)));
    when(payments.applyWorkerStatus(new PaymentStatusChanged("order-1", 1, "SUCCEEDED", "SUCCEEDED", "hold-1", "ledger-1"))).thenReturn(Mono.empty());
    handle();
    var calls = inOrder(payments, manager);
    calls.verify(payments).findByOrderId("order-1");
    calls.verify(payments).applyWorkerStatus(new PaymentStatusChanged("order-1", 1, "SUCCEEDED", "SUCCEEDED", "hold-1", "ledger-1"));
    calls.verify(manager).commit(tx);
  }
  @Test void duplicateReplyDoesNotUpdateAgain() throws Exception {
    when(inbox.insertIfAbsent(anyString(), eq(eventId))).thenReturn(Mono.just(false));
    handle();
    verifyNoInteractions(payments);
  }
  @Test void missingOrderRollsBackInboxSoReplyCanRetry() {
    when(inbox.insertIfAbsent(anyString(), eq(eventId))).thenReturn(Mono.just(true));
    when(payments.findByOrderId("order-1")).thenReturn(Mono.empty());
    assertThrows(IllegalStateException.class, this::handle);
    verify(manager).rollback(tx);
    verify(manager, never()).commit(any());
  }
}
