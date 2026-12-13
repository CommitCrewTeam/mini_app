package com.miniecommerce.paymentworker.app.service;

import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentPartnerPort;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentTransactionPort;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentAttemptRepositoryPort;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import com.miniecommerce.paymentworker.domain.PaymentWorkerOutboxMessage;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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
    final PaymentCommand command = new PaymentCommand("order-1", 2L, 100, "VND");
    final ArgumentCaptor<PaymentWorkerOutboxMessage> message = ArgumentCaptor.forClass(PaymentWorkerOutboxMessage.class);
    PaymentWorkerService service;

    @BeforeEach
    void setup() {
        when(manager.getReactiveTransaction(any())).thenReturn(Mono.just(tx));
        when(manager.commit(tx)).thenReturn(Mono.empty());
        when(manager.rollback(tx)).thenReturn(Mono.empty());
        service = new PaymentWorkerService(repository, partner, transaction, outbox,
                new PaymentAttemptRecordMapperImpl(), TransactionalOperator.create(manager),
                new ObjectMapper(), "payment_worker_execute_order_reply");
    }

    PaymentAttemptRecord attempt(PaymentStatus status) {
        return new PaymentAttemptRecord(command, status, "hold-1", null, 0);
    }

    void acceptedTransition() {
        when(repository.transition(anyString(), any(), anyLong(), any(), nullable(String.class), nullable(String.class)))
                .thenReturn(Mono.just(true));
    }

    void outboxAcceptsAppend() {
        when(outbox.append(any(PaymentWorkerOutboxMessage.class))).thenReturn(Mono.empty());
    }

    @Test
    void createPaymentAttemptMapsToView() {
        when(repository.createIfAbsent(command, PaymentStatus.PENDING))
                .thenReturn(Mono.just(attempt(PaymentStatus.PENDING)));
        StepVerifier.create(service.createPaymentAttempt(command))
                .expectNext(new PaymentView("order-1", PaymentStatus.PENDING, "hold-1", null))
                .verifyComplete();
    }

    @Test
    void pendingAttemptStartsByHoldingFundsWithoutCallingPartner() {
        acceptedTransition();
        outboxAcceptsAppend();
        when(transaction.createTransaction(command))
                .thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.HOLD_PENDING, null, null)));
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.PENDING))).verifyComplete();
        verify(repository).transition("order-1", PaymentStatus.PENDING, 0L, PaymentStatus.HOLD_PENDING, null, null);
        verify(outbox).append(message.capture());
        assertReply(message.getValue(), "HOLDING");
        verifyNoInteractions(partner);
    }

    @Test
    void heldFundsMoveToAuthorizationPending() {
        acceptedTransition();
        outboxAcceptsAppend();
        when(transaction.createTransaction(command))
                .thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.HELD, "hold-1", null)));
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.HOLD_PENDING))).verifyComplete();
        verify(repository).transition("order-1", PaymentStatus.HOLD_PENDING, 0L, PaymentStatus.AUTHORIZATION_PENDING, "hold-1", null);
        verify(outbox).append(message.capture());
        assertReply(message.getValue(), "AUTHORIZING");
        verifyNoInteractions(partner);
    }

    @Test
    void authorizationPendingCallsPartnerWithoutNewReply() {
        when(partner.requestAuthorization(any())).thenReturn(Mono.empty());
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.AUTHORIZATION_PENDING))).verifyComplete();
        verify(partner).requestAuthorization(attempt(PaymentStatus.AUTHORIZATION_PENDING));
        verifyNoInteractions(repository, outbox);
    }

    @Test
    void authorizedAttemptMovesToCapturePending() {
        acceptedTransition();
        outboxAcceptsAppend();
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.AUTHORIZED))).verifyComplete();
        verify(repository).transition("order-1", PaymentStatus.AUTHORIZED, 0L, PaymentStatus.CAPTURE_PENDING, "hold-1", null);
        verify(outbox).append(message.capture());
        assertReply(message.getValue(), "CAPTURING");
    }

    @Test
    void capturePendingCallsPartnerWithoutNewReply() {
        when(partner.requestCapture(any())).thenReturn(Mono.empty());
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.CAPTURE_PENDING))).verifyComplete();
        verify(partner).requestCapture(attempt(PaymentStatus.CAPTURE_PENDING));
        verifyNoInteractions(repository, outbox);
    }

    @Test
    void capturedAttemptPostsToLedgerAndSucceeds() {
        acceptedTransition();
        outboxAcceptsAppend();
        when(transaction.requestPosting("order-1"))
                .thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.SUCCEEDED, "hold-1", "ledger-1")));
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.CAPTURED))).verifyComplete();
        verify(repository).transition("order-1", PaymentStatus.CAPTURED, 0L, PaymentStatus.SUCCEEDED, "hold-1", "ledger-1");
        verify(outbox).append(message.capture());
        assertReply(message.getValue(), "SUCCEEDED");
    }

    @Test
    void partnerDeclineMovesToReversalWithoutLedgerCall() {
        acceptedTransition();
        outboxAcceptsAppend();
        when(repository.findByOrderId("order-1")).thenReturn(Mono.just(attempt(PaymentStatus.AUTHORIZATION_PENDING)));
        StepVerifier.create(service.applyPartnerCallback("order-1", "AUTHORIZATION", "DECLINED")).verifyComplete();
        verify(repository).transition("order-1", PaymentStatus.AUTHORIZATION_PENDING, 0L, PaymentStatus.REVERSAL_PENDING, "hold-1", null);
        verify(outbox).append(message.capture());
        assertReply(message.getValue(), "REVERSING");
        verifyNoInteractions(transaction, partner);
    }

    @Test
    void reversalPendingReleasesHold() {
        acceptedTransition();
        outboxAcceptsAppend();
        when(transaction.requestRelease("order-1"))
                .thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.FAILED, "hold-1", null)));
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.REVERSAL_PENDING))).verifyComplete();
        verify(repository).transition("order-1", PaymentStatus.REVERSAL_PENDING, 0L, PaymentStatus.REVERSED, "hold-1", null);
        verify(outbox).append(message.capture());
        assertReply(message.getValue(), "REVERSED");
    }

    @Test
    void injectedPaymentFaultFailsTheAttempt() {
        acceptedTransition();
        outboxAcceptsAppend();
        var faulted = new PaymentCommand("order-1", 2L, 100, "VND",
                java.util.List.of(com.miniecommerce.common.domain.SagaStepFail.PAYMENT));
        StepVerifier.create(service.processNextPaymentStep(
                new PaymentAttemptRecord(faulted, PaymentStatus.PENDING, null, null, 0))).verifyComplete();
        verify(repository).transition("order-1", PaymentStatus.PENDING, 0L, PaymentStatus.FAILED, null, null);
        verify(outbox).append(message.capture());
        assertReply(message.getValue(), "FAILED");
        verifyNoInteractions(transaction, partner);
    }

    @Test
    void lostClaimDoesNotPublishReplyOrCallPartner() {
        when(repository.transition("order-1", PaymentStatus.AUTHORIZED, 0L, PaymentStatus.CAPTURE_PENDING, "hold-1", null))
                .thenReturn(Mono.just(false));
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.AUTHORIZED))).verifyComplete();
        verifyNoInteractions(partner, outbox);
    }

    @Test
    void replyWriteFailureRollsBackTransition() {
        acceptedTransition();
        when(transaction.requestPosting("order-1"))
                .thenReturn(Mono.just(new PaymentView("order-1", PaymentStatus.SUCCEEDED, "hold-1", "ledger-1")));
        when(outbox.append(any(PaymentWorkerOutboxMessage.class)))
                .thenReturn(Mono.error(new IllegalStateException("outbox unavailable")));
        StepVerifier.create(service.processNextPaymentStep(attempt(PaymentStatus.CAPTURED)))
                .expectError(IllegalStateException.class).verify();
        verify(manager).rollback(tx);
        verify(manager, never()).commit(any());
    }

    private static void assertReply(PaymentWorkerOutboxMessage message, String wireState) {
        org.junit.jupiter.api.Assertions.assertEquals("PaymentWorkerExecuted", message.eventType());
        org.junit.jupiter.api.Assertions.assertEquals("payment_worker_execute_order_reply", message.topic());
        try {
            var data = new ObjectMapper().readTree(message.payload());
            org.junit.jupiter.api.Assertions.assertEquals(wireState, data.get("paymentWorkerSagaState").asText());
        } catch (Exception e) {
            org.junit.jupiter.api.Assertions.fail("Cannot parse reply payload: " + e.getMessage());
        }
    }
}
