package com.miniecommerce.paymentworker.adapter.inbound.messaging;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentworker.app.port.inbound.PaymentWorkerUseCase;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.InboxPort;
import jakarta.validation.Validator;
import java.util.Set;
import java.util.UUID;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.*;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
class StartPaymentCommandListenerTest {
  final InboxPort inbox = mock(InboxPort.class);
  final PaymentWorkerUseCase payments = mock(PaymentWorkerUseCase.class);
  final ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
  final ReactiveTransaction tx = mock(ReactiveTransaction.class);
  StartPaymentCommandListener listener;
  @BeforeEach void setup() {
    Validator validator = mock(Validator.class);
    when(validator.validate(any())).thenReturn(Set.of());
    when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
    when(manager.commit(tx)).thenReturn(Mono.empty());
    when(manager.rollback(tx)).thenReturn(Mono.empty());
    listener = new StartPaymentCommandListener(new ObjectMapper(), validator, payments, inbox, TransactionalOperator.create(manager));
  }
  void handle() throws Exception {
    listener.handle("{\"orderId\":\"p1\",\"sourceAccount\":\"00000000-0000-0000-0000-000000000001\",\"amount\":100,\"currency\":\"VND\"}",
        UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8));
  }
  @Test void duplicateCommandDoesNotRestartSaga() throws Exception {
    when(inbox.insertIfAbsent(anyString(), any())).thenReturn(Mono.just(false));
    handle();
    verifyNoInteractions(payments);
    verify(manager).commit(tx);
  }
  @Test void sagaFailureRollsBackCommandInbox() {
    when(inbox.insertIfAbsent(anyString(), any())).thenReturn(Mono.just(true));
    when(payments.createPaymentAttempt(any())).thenReturn(Mono.error(new IllegalStateException("database unavailable")));
    assertThrows(IllegalStateException.class, this::handle);
    verify(manager).rollback(tx);
    verify(manager, never()).commit(tx);
  }
}
