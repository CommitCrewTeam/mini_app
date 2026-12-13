package com.miniecommerce.transaction.app.service;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.junit.jupiter.api.Assertions.*;

import com.miniecommerce.transaction.app.port.outbound.client.AccountBalancePort;
import com.miniecommerce.transaction.app.port.outbound.persistence.PaymentTransactionRepositoryPort;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.*;
import com.miniecommerce.transaction.domain.PaymentTransactionRecord;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class TransactionProcessingServiceTest {
    final PaymentTransactionRepositoryPort repository = mock(PaymentTransactionRepositoryPort.class);
    final AccountBalancePort account = mock(AccountBalancePort.class);
    final TransactionProcessingService service = new TransactionProcessingService(repository, account);
    final PaymentCommand command = new PaymentCommand("order-1", 2L, 100, "VND");
    final Long settlement = 1L;

    PaymentTransactionRecord row(PaymentStatus status) {
        return new PaymentTransactionRecord(command, status, "hold-1", "ledger-1", settlement);
    }

    AccountReply reply(boolean success) {
        return new AccountReply(null, null, null, "hold-1", null, success,
                success ? null : "DECLINED", null, null, 1, null, "ledger-1");
    }

    @Test
    void holdReturnsHeldOnlyAfterBalanceCallAndPersistence() {
        when(repository.createIfAbsent(command, PaymentStatus.HOLD_PENDING)).thenReturn(Mono.just(row(PaymentStatus.HOLD_PENDING)));
        when(account.executeBalanceCommand(any())).thenReturn(Mono.just(reply(true)));
        when(repository.updatePaymentState("order-1", PaymentStatus.HELD, "hold-1", null)).thenReturn(Mono.empty());
        when(repository.findByOrderId("order-1")).thenReturn(Mono.just(row(PaymentStatus.HELD)));
        StepVerifier.create(service.createTransaction(command)).assertNext(result -> assertEquals(PaymentStatus.HELD, result.status())).verifyComplete();
        var calls = inOrder(account, repository);
        calls.verify(account).executeBalanceCommand(row(PaymentStatus.HOLD_PENDING).buildBalanceCommand("HOLD"));
        calls.verify(repository).updatePaymentState("order-1", PaymentStatus.HELD, "hold-1", null);
        calls.verify(repository).findByOrderId("order-1");
    }

    @ParameterizedTest
    @CsvSource({"POST_PENDING,SUCCEEDED,POST", "RELEASE_PENDING,FAILED,RELEASE"})
    void settlementReturnsCompletedResult(PaymentStatus pending, PaymentStatus completed, String action) {
        when(repository.requestSettlement("order-1", pending)).thenReturn(Mono.just(row(pending)));
        when(account.executeBalanceCommand(any())).thenReturn(Mono.just(reply(true)));
        when(repository.updatePaymentState("order-1", completed, "hold-1", "ledger-1")).thenReturn(Mono.empty());
        when(repository.findByOrderId("order-1")).thenReturn(Mono.just(row(completed)));
        StepVerifier.create(action.equals("POST") ? service.requestPosting("order-1") : service.requestRelease("order-1"))
                .assertNext(result -> assertEquals(completed, result.status())).verifyComplete();
        verify(account).executeBalanceCommand(row(pending).buildBalanceCommand(action));
    }

    @Test
    void completedHoldReplayDoesNotCallBalanceAgain() {
        when(repository.createIfAbsent(command, PaymentStatus.HOLD_PENDING)).thenReturn(Mono.just(row(PaymentStatus.HELD)));
        StepVerifier.create(service.createTransaction(command)).expectNext(row(PaymentStatus.HELD).toPaymentView()).verifyComplete();
        verifyNoInteractions(account);
    }

    @Test
    void completedPostReplayDoesNotCallBalanceAgain() {
        when(repository.requestSettlement("order-1", PaymentStatus.POST_PENDING)).thenReturn(Mono.just(row(PaymentStatus.SUCCEEDED)));
        StepVerifier.create(service.requestPosting("order-1")).expectNext(row(PaymentStatus.SUCCEEDED).toPaymentView()).verifyComplete();
        verifyNoInteractions(account);
    }

    @Test
    void timeoutPropagatesAndRetryUsesSameOperationKey() {
        when(repository.createIfAbsent(command, PaymentStatus.HOLD_PENDING)).thenReturn(Mono.just(row(PaymentStatus.HOLD_PENDING)));
        when(account.executeBalanceCommand(any())).thenReturn(Mono.error(new IllegalStateException("timeout")));
        StepVerifier.create(service.createTransaction(command)).expectErrorMessage("timeout").verify();
        StepVerifier.create(service.createTransaction(command)).expectErrorMessage("timeout").verify();
        verify(account, times(2)).executeBalanceCommand(row(PaymentStatus.HOLD_PENDING).buildBalanceCommand("HOLD"));
        verify(repository, never()).updatePaymentState(anyString(), any(), any(), any());
    }

    @Test
    void emptyBalanceResponseIsNotReportedAsSuccess() {
        when(repository.createIfAbsent(command, PaymentStatus.HOLD_PENDING)).thenReturn(Mono.just(row(PaymentStatus.HOLD_PENDING)));
        when(account.executeBalanceCommand(any())).thenReturn(Mono.empty());
        StepVerifier.create(service.createTransaction(command)).expectErrorMessage("Empty account response").verify();
    }

    @Test
    void conflictingSettlementDoesNotCallBalance() {
        when(repository.requestSettlement("order-1", PaymentStatus.POST_PENDING)).thenReturn(Mono.just(row(PaymentStatus.RELEASE_PENDING)));
        StepVerifier.create(service.requestPosting("order-1")).expectErrorSatisfies(error ->
                assertEquals(409, ((ResponseStatusException) error).getStatusCode().value())).verify();
        verifyNoInteractions(account);
    }
}
