package com.miniecommerce.paymentworker.app.service;

import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentPartnerPort;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentTransactionPort;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentAttemptRepositoryPort;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.ReactiveTransaction;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class PaymentWorkerServiceTest {
  final PaymentAttemptRepositoryPort repository = mock(PaymentAttemptRepositoryPort.class);
  final PaymentPartnerPort partner = mock(PaymentPartnerPort.class);
  final PaymentTransactionPort transaction = mock(PaymentTransactionPort.class);
  final PaymentWorkerOutboxRepositoryPort outbox = mock(PaymentWorkerOutboxRepositoryPort.class);
  final ReactiveTransactionManager manager = mock(ReactiveTransactionManager.class);
  final ReactiveTransaction tx = mock(ReactiveTransaction.class);
  final PaymentCommand command = new PaymentCommand("order-1", UUID.randomUUID(), 100, "VND");
  PaymentWorkerService service;
  @BeforeEach void setup() {
    when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
    when(manager.commit(tx)).thenReturn(Mono.empty());
    when(manager.rollback(tx)).thenReturn(Mono.empty());
    when(repository.transition(anyString(), any(), anyLong(), any(), nullable(String.class), nullable(String.class))).thenReturn(Mono.just(true));
    when(outbox.append(anyString(), anyString(), anyString(), anyString(), anyString(), anyLong())).thenReturn(Mono.empty());
    service = new PaymentWorkerService(repository, partner, transaction, outbox,
        TransactionalOperator.create(manager), new ObjectMapper(), "payment_worker_execute_order_reply");
  }
  PaymentAttemptRecord attempt(PaymentStatus status) {
    return new PaymentAttemptRecord(command, status, "hold-1", null);
  }
  @Test void startsByHoldingFundsWithoutCallingPartner() {
    when(transaction.createTransaction(command)).thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.HOLD_PENDING, null, null)));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.PENDING))).verifyComplete();
    verify(repository).transition("order-1", PaymentStatus.PENDING, 0L, PaymentStatus.HOLD_PENDING, null, null);
    verifyNoInteractions(partner);
    verify(outbox).append(anyString(), eq("order-1"), anyString(), eq("PaymentStatusChanged"), anyString(), eq(1L));
  }
  @Test void heldFundsEnablePartnerStep() {
    when(transaction.createTransaction(command)).thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.HELD, "hold-1", null)));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.HOLD_PENDING))).verifyComplete();
    verify(repository).transition("order-1", PaymentStatus.HOLD_PENDING, 0L, PaymentStatus.PAYMENT_PENDING, "hold-1", null);
    verifyNoInteractions(partner);
    verify(outbox).append(anyString(), eq("order-1"), anyString(), eq("PaymentStatusChanged"), anyString(), eq(1L));
  }
  @ParameterizedTest @CsvSource({"SUCCEEDED,POST_PENDING", "FAILED,RELEASE_PENDING", "UNKNOWN,UNKNOWN"})
  void partnerResultDoesNotFinishSagaBeforeSettlement(PaymentStatus result, PaymentStatus next) {
    when(partner.submitPayment(command)).thenReturn(Mono.just(result));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.PAYMENT_PENDING))).verifyComplete();
    var calls = inOrder(repository, partner);
    calls.verify(repository).transition("order-1", PaymentStatus.PAYMENT_PENDING, 0L, PaymentStatus.SENT, "hold-1", null);
    calls.verify(partner).submitPayment(command);
    verify(repository).transition("order-1", PaymentStatus.SENT, 1L, next, "hold-1", null);
    verifyNoInteractions(transaction);
  }
  @Test void lostClaimDoesNotCallPartner() {
    when(repository.transition("order-1", PaymentStatus.PAYMENT_PENDING, 0L, PaymentStatus.SENT, "hold-1", null)).thenReturn(Mono.just(false));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.PAYMENT_PENDING))).verifyComplete();
    verifyNoInteractions(partner, outbox, transaction);
  }
  @Test void ambiguousPartnerErrorKeepsHoldAndBecomesUnknown() {
    when(partner.submitPayment(command)).thenReturn(Mono.error(new java.util.concurrent.TimeoutException()));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.PAYMENT_PENDING))).verifyComplete();
    verify(repository).transition("order-1", PaymentStatus.SENT, 1L, PaymentStatus.UNKNOWN, "hold-1", null);
    verifyNoInteractions(transaction);
  }
  @Test void restartQueriesInsteadOfSubmittingAgain() {
    when(partner.queryPaymentStatus("order-1")).thenReturn(Mono.just(PaymentStatus.SUCCEEDED));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.SENT))).verifyComplete();
    verify(partner, never()).submitPayment(any());
    verify(repository).transition("order-1", PaymentStatus.SENT, 0L, PaymentStatus.POST_PENDING, "hold-1", null);
  }
  @ParameterizedTest @CsvSource({"POST_PENDING,SUCCEEDED", "RELEASE_PENDING,FAILED"})
  void terminalSettlementCommitsReplyWithState(PaymentStatus pending, PaymentStatus result) {
    var response = Mono.just(new PaymentView("order-1", result, "hold-1", "ledger-1"));
    if (pending == PaymentStatus.POST_PENDING) when(transaction.requestPosting("order-1")).thenReturn(response);
    else when(transaction.requestRelease("order-1")).thenReturn(response);
    StepVerifier.create(service.processNextPaymentStep(attempt(pending))).verifyComplete();
    var calls = inOrder(repository, outbox, manager);
    calls.verify(repository).transition("order-1", pending, 0L, result, "hold-1", "ledger-1");
    calls.verify(outbox).append(anyString(), eq("order-1"), eq("payment_worker_execute_order_reply"), eq("PaymentStatusChanged"), contains(result.name()), eq(1L));
    calls.verify(manager).commit(tx);
  }
  @Test void replyWriteFailureRollsBackTerminalState() {
    when(transaction.requestPosting("order-1")).thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.SUCCEEDED, "hold-1", "ledger-1")));
    when(outbox.append(anyString(), anyString(), anyString(), anyString(), anyString(), anyLong())).thenReturn(Mono.error(new IllegalStateException("outbox unavailable")));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.POST_PENDING))).expectError(IllegalStateException.class).verify();
    verify(manager).rollback(tx);
    verify(manager, never()).commit(any());
  }
  @Test void staleTransitionCannotPublishResult() {
    when(transaction.requestPosting("order-1")).thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.SUCCEEDED, "hold-1", "ledger-1")));
    when(repository.transition(anyString(), any(), anyLong(), any(), nullable(String.class), nullable(String.class))).thenReturn(Mono.just(false));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.POST_PENDING))).verifyComplete();
    verifyNoInteractions(outbox);
  }
  @Test void claimReplyAndCommitMustFinishBeforeCallingPartner() {
    when(partner.submitPayment(command)).thenReturn(Mono.just(PaymentStatus.SUCCEEDED));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.PAYMENT_PENDING))).verifyComplete();
    var calls = inOrder(outbox, manager, partner);
    calls.verify(outbox).append(anyString(), eq("order-1"), anyString(), eq("PaymentStatusChanged"), contains("SENT"), eq(1L));
    calls.verify(manager).commit(tx);
    calls.verify(partner).submitPayment(command);
    calls.verify(outbox).append(anyString(), eq("order-1"), anyString(), eq("PaymentStatusChanged"), contains("POST_PENDING"), eq(2L));
  }
  @Test void failedClaimCommitMustNotCallPartner() {
    when(manager.commit(tx)).thenReturn(Mono.error(new IllegalStateException("commit failed")));
    StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.PAYMENT_PENDING)))
        .expectErrorMessage("commit failed").verify();
    verifyNoInteractions(partner);
  }
}
