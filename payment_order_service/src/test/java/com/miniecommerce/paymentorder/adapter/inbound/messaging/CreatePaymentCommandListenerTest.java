package com.miniecommerce.paymentorder.adapter.inbound.messaging;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentorder.app.port.inbound.PaymentOrderUseCase;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.InboxPort;
import com.miniecommerce.paymentorder.app.port.outbound.persistence.PaymentOrderOutboxRepositoryPort;
import com.miniecommerce.paymentorder.domain.PaymentOrderPojo.*;
import jakarta.validation.Validator;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

class CreatePaymentCommandListenerTest {
  final InboxPort inbox = mock(InboxPort.class);
  final PaymentOrderUseCase payments = mock(PaymentOrderUseCase.class);
  final PaymentOrderOutboxRepositoryPort outbox = mock(PaymentOrderOutboxRepositoryPort.class);
  final ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
  final ReactiveTransaction tx = mock(ReactiveTransaction.class);
  final ObjectMapper mapper = new ObjectMapper();
  final PaymentCommand command = new PaymentCommand("order-1", UUID.randomUUID(), 100, "VND");
  final UUID eventId = UUID.randomUUID();
  CreatePaymentCommandListener listener;

  @BeforeEach void setup() {
    Validator validator = mock(Validator.class);
    when(validator.validate(any())).thenReturn(Set.of());
    when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
    when(manager.commit(tx)).thenReturn(Mono.empty());
    when(manager.rollback(tx)).thenReturn(Mono.empty());
    listener = new CreatePaymentCommandListener(mapper, validator, payments, inbox,
        TransactionalOperator.create(manager), outbox, "payment_worker_execute_order_command");
  }

  void handle() throws Exception {
    listener.handle(mapper.writeValueAsString(command), eventId.toString().getBytes(StandardCharsets.UTF_8));
  }

  @Test void commitsOnlyAfterAllThreeWrites() throws Exception {
    when(inbox.insertIfAbsent(anyString(), eq(eventId))).thenReturn(Mono.just(true));
    when(payments.createPaymentOrder(command)).thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.PENDING, null, null)));
    when(outbox.append(anyString(), anyString(), anyString(), anyString(), anyString())).thenReturn(Mono.empty());
    handle();
    var order = inOrder(inbox, payments, outbox, manager);
    order.verify(inbox).insertIfAbsent("payment-order.create-payment", eventId);
    order.verify(payments).createPaymentOrder(command);
    order.verify(outbox).append(anyString(), eq("order-1"), eq("payment_worker_execute_order_command"),
        eq("StartPaymentCommand"), eq(mapper.writeValueAsString(command)));
    order.verify(manager).commit(tx);
    verify(manager, never()).rollback(any());
  }

  @Test void redeliveryDoesNotCreateAnotherPaymentOrOutbox() throws Exception {
    when(inbox.insertIfAbsent(anyString(), eq(eventId))).thenReturn(Mono.just(false));
    handle();
    verifyNoInteractions(payments, outbox);
    verify(manager).commit(tx);
  }

  @Test void outboxFailureRollsBackAndPropagatesToKafka() {
    when(inbox.insertIfAbsent(anyString(), eq(eventId))).thenReturn(Mono.just(true));
    when(payments.createPaymentOrder(command)).thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.PENDING, null, null)));
    when(outbox.append(anyString(), anyString(), anyString(), anyString(), anyString()))
        .thenReturn(Mono.error(new IllegalStateException("outbox unavailable")));
    assertThrows(IllegalStateException.class, this::handle);
    verify(manager).rollback(tx);
    verify(manager, never()).commit(any());
  }
}
