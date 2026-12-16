package com.miniecommerce.transaction.app.service;

import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.*;
import com.miniecommerce.transaction.app.port.inbound.PaymentTransactionUseCase;
import com.miniecommerce.transaction.app.port.outbound.client.AccountBalancePort;
import com.miniecommerce.transaction.app.port.outbound.persistence.PaymentTransactionRepositoryPort;
import com.miniecommerce.transaction.domain.PaymentTransactionRecord;
import com.miniecommerce.transaction.domain.enums.AccountAction;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@Service
public class TransactionProcessingService implements PaymentTransactionUseCase {
    private final PaymentTransactionRepositoryPort transactionRepository;

    @FlowStep(
            flow = "place_order",
            id = "transaction.create",
            next = {
                    @FlowNext(step = "transaction.process", via = FlowTransport.LOCAL, when = "Execute HOLD before responding")
            })
    public Mono<PaymentView> createTransaction(PaymentCommand command) {
        return transactionRepository
                .createIfAbsent(command, PaymentStatus.HOLD_PENDING)
                .flatMap(transaction -> transaction.status() == PaymentStatus.HOLD_PENDING
                        ? executeAndReload(transaction)
                        : Mono.just(transaction.toPaymentView()));
    }

    @FlowStep(
            flow = "place_order",
            id = "transaction.find")
    public Mono<PaymentView> findByOrderId(String orderId) {
        return transactionRepository
                .findByOrderId(orderId)
                .map(PaymentTransactionRecord::toPaymentView);
    }

    private final AccountBalancePort accountBalanceClient;

    public TransactionProcessingService(
            PaymentTransactionRepositoryPort transactionRepository,
            AccountBalancePort accountBalanceClient) {
        this.transactionRepository = transactionRepository;
        this.accountBalanceClient = accountBalanceClient;
    }

    @FlowStep(
            flow = "place_order",
            id = "transaction.post",
            next = {
                    @FlowNext(step = "transaction.process", via = FlowTransport.LOCAL, when = "Execute POST before responding")
            })
    public Mono<PaymentView> requestPosting(String orderId) {
        return requestSettlementStateChange(
                orderId, PaymentStatus.POST_PENDING, PaymentStatus.SUCCEEDED);
    }

    @FlowStep(
            flow = "place_order",
            id = "transaction.release",
            next = {
                    @FlowNext(step = "transaction.process", via = FlowTransport.LOCAL, when = "Execute RELEASE before responding")
            })
    public Mono<PaymentView> requestRelease(String orderId) {
        return requestSettlementStateChange(
                orderId, PaymentStatus.RELEASE_PENDING, PaymentStatus.FAILED);
    }

    private Mono<PaymentView> requestSettlementStateChange(
            String orderId, PaymentStatus pending, PaymentStatus completed) {
        // Atomic HELD -> pending transition: conflicting post/release requests cannot both win.
        return transactionRepository
                .requestSettlement(orderId, pending)
                .switchIfEmpty(Mono.error(new ResponseStatusException(HttpStatus.NOT_FOUND)))
                .flatMap(
                        transaction ->
                                transaction.status() == pending
                                        ? executeAndReload(transaction)
                                        : transaction.status() == completed
                                          ? Mono.just(transaction.toPaymentView())
                                          : Mono.error(
                                        new ResponseStatusException(
                                                HttpStatus.CONFLICT,
                                                "Transaction cannot " + pending + " from " + transaction.status())));
    }

    private Mono<PaymentView> executeAndReload(PaymentTransactionRecord transaction) {
        // Persisted intent survives a timeout; caller retries the same operation key.
        return processNextTransactionStep(transaction)
                .then(Mono.defer(() -> transactionRepository.findByOrderId(transaction.command().orderId())))
                .switchIfEmpty(Mono.error(new IllegalStateException("Transaction disappeared after execution")))
                .map(PaymentTransactionRecord::toPaymentView);
    }

    @FlowStep(
            flow = "place_order",
            id = "transaction.process",
            next = {
                    @FlowNext(step = "auth.balance_command", via = FlowTransport.HTTP, when = "HOLD_PENDING -> HOLD, POST_PENDING -> POST, RELEASE_PENDING -> RELEASE")
            })
    public Mono<Void> processNextTransactionStep(PaymentTransactionRecord transaction) {
        var paymentCommand = transaction.command();
        return switch (transaction.status()) {
            case HOLD_PENDING -> accountBalanceClient
                    .executeBalanceCommand(transaction.buildBalanceCommand(AccountAction.HOLD))
                    .switchIfEmpty(Mono.error(new IllegalStateException("Empty account response")))
                    .flatMap(
                            reply ->
                                    transactionRepository.updatePaymentState(
                                            paymentCommand.orderId(),
                                            reply.succeeded() ? PaymentStatus.HELD : PaymentStatus.FAILED,
                                            reply.holdId(),
                                            null));
            case POST_PENDING -> accountBalanceClient
                    .executeBalanceCommand(transaction.buildBalanceCommand(AccountAction.POST))
                    .switchIfEmpty(Mono.error(new IllegalStateException("Empty account response")))
                    .flatMap(
                            reply ->
                                    reply.succeeded()
                                            ? transactionRepository.updatePaymentState(
                                            paymentCommand.orderId(),
                                            PaymentStatus.SUCCEEDED,
                                            transaction.holdId(),
                                            reply.ledgerTxnId())
                                            : Mono.error(
                                            new IllegalStateException(
                                                    "Account post needs attention: " + reply.failureCode())));
            case RELEASE_PENDING -> accountBalanceClient
                    .executeBalanceCommand(transaction.buildBalanceCommand(AccountAction.RELEASE))
                    .switchIfEmpty(Mono.error(new IllegalStateException("Empty account response")))
                    .flatMap(
                            reply ->
                                    reply.succeeded()
                                            ? transactionRepository.updatePaymentState(
                                            paymentCommand.orderId(),
                                            PaymentStatus.FAILED,
                                            transaction.holdId(),
                                            reply.ledgerTxnId())
                                            : Mono.error(
                                            new IllegalStateException(
                                                    "Account release needs attention: " + reply.failureCode())));
            default -> Mono.empty();
        };
    }
}
