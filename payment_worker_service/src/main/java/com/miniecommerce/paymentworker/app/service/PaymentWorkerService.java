package com.miniecommerce.paymentworker.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.paymentworker.domain.PaymentWorkerSagaState;
import com.miniecommerce.common.saga.SagaFaults;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentPartnerPort;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentTransactionPort;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentAttemptRepositoryPort;
import com.miniecommerce.paymentworker.domain.PaymentWorkerOutboxMessage;
import com.miniecommerce.paymentworker.domain.event.PaymentWorkerExecuted;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import com.miniecommerce.paymentworker.app.port.inbound.PaymentWorkerUseCase;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

import java.util.UUID;

/**
 * Durable saga:
 *
 * <pre>
 * PENDING -> HOLD -> AUTHORIZATION_PENDING -> AUTHORIZED -> CAPTURE_PENDING
 *   -> CAPTURED -> POST (ledger + balance) -> SUCCEEDED
 *
 * partner decline/failure -> REVERSAL_PENDING -> RELEASE (held_amount) -> REVERSED
 * </pre>
 */
@Service
public class PaymentWorkerService implements PaymentWorkerUseCase {
    private final PaymentAttemptRepositoryPort repository;
    private final PaymentPartnerPort partner;
    private final PaymentTransactionPort transaction;
    private final PaymentWorkerOutboxRepositoryPort outbox;
    private final PaymentAttemptRecordMapper recordMapper;
    private final TransactionalOperator tx;
    private final ObjectMapper mapper;
    private final String replyTopic;

    public PaymentWorkerService(PaymentAttemptRepositoryPort repository, PaymentPartnerPort partner,
                                PaymentTransactionPort transaction, PaymentWorkerOutboxRepositoryPort outbox,
                                PaymentAttemptRecordMapper recordMapper,
                                TransactionalOperator tx, ObjectMapper mapper,
                                @Value("${app.kafka.topics.worker-reply:payment_worker.execute_order.reply.payment_order}") String replyTopic) {
        this.repository = repository;
        this.partner = partner;
        this.transaction = transaction;
        this.outbox = outbox;
        this.recordMapper = recordMapper;
        this.tx = tx;
        this.mapper = mapper;
        this.replyTopic = replyTopic;
    }

    @FlowStep(flow = "place_order", id = "payment_worker.create")
    public Mono<PaymentView> createPaymentAttempt(PaymentCommand command) {
        return repository.createIfAbsent(command, PaymentStatus.PENDING).map(recordMapper::toView);
    }

    @FlowStep(flow = "place_order", id = "payment_worker.find")
    public Mono<PaymentView> findByOrderId(String id) {
        return repository.findByOrderId(id).map(recordMapper::toView);
    }

    @FlowStep(flow = "place_order", id = "payment_worker.process")
    public Mono<Void> processNextPaymentStep(PaymentAttemptRecord attempt) {
        // Fail before the first external money operation. The outbox injection decides whether
        // to deliver this FAILED reply (MESSAGE_ERROR) or withhold it (TIMEOUT).
        if (attempt.status() == PaymentStatus.PENDING
                && SagaFaults.matches(attempt.command().sagaStepFail(), SagaStepFail.PAYMENT)) {
            return transition(attempt, PaymentStatus.FAILED, null, null);
        }
        String id = attempt.command().orderId();
        return switch (attempt.status()) {
            case PENDING, HOLD_PENDING ->
                    transaction.createTransaction(attempt.command()).flatMap(result -> holdResult(attempt, result));
            // The worker calls the partner only after HOLD committed and the saga moved to a pending state.
            case AUTHORIZATION_PENDING -> partner.requestAuthorization(attempt).then();
            case AUTHORIZED -> transition(attempt, PaymentStatus.CAPTURE_PENDING,
                    attempt.holdId(), attempt.ledgerTxnId());
            case CAPTURE_PENDING -> partner.requestCapture(attempt).then();
            // Ledger and real balance move only after the partner captured successfully.
            case CAPTURED -> transaction.requestPosting(id)
                    .flatMap(result -> postingResult(attempt, result));
            // Partner declined or capture failed: release the reservation, never write the ledger.
            case REVERSAL_PENDING -> transaction.requestRelease(id)
                    .flatMap(result -> reversalResult(attempt, result));
            default -> Mono.empty();
        };
    }

    @FlowStep(
            flow = "place_order",
            id = "payment_worker.partner_callback",
            next = {
                    @FlowNext(step = "payment_worker.process", via = FlowTransport.LOCAL,
                            when = "AUTHORIZED -> capture, CAPTURED -> ledger post, decline -> release hold")
            })
    public Mono<Void> applyPartnerCallback(String orderId, String operation, String result) {
        return repository.findByOrderId(orderId)
                .switchIfEmpty(Mono.error(
                        new ResponseStatusException(HttpStatus.NOT_FOUND, "Payment attempt not found: " + orderId)))
                .flatMap(attempt -> {
                    PaymentStatus expected = expectedStatus(operation);
                    if (attempt.status() != expected) {
                        // Duplicate or stale callback: the saga already moved on.
                        return Mono.empty();
                    }
                    return transition(attempt, callbackResult(operation, result),
                            attempt.holdId(), attempt.ledgerTxnId());
                });
    }

    private PaymentStatus expectedStatus(String operation) {
        return switch (operation) {
            case "AUTHORIZATION" -> PaymentStatus.AUTHORIZATION_PENDING;
            case "CAPTURE" -> PaymentStatus.CAPTURE_PENDING;
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Unknown partner operation: " + operation);
        };
    }

    private PaymentStatus callbackResult(String operation, String result) {
        return switch (operation + ":" + result) {
            case "AUTHORIZATION:AUTHORIZED" -> PaymentStatus.AUTHORIZED;
            case "AUTHORIZATION:DECLINED", "CAPTURE:FAILED" -> PaymentStatus.REVERSAL_PENDING;
            case "CAPTURE:CAPTURED" -> PaymentStatus.CAPTURED;
            default -> throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Unknown partner result: " + operation + ":" + result);
        };
    }

    private Mono<Void> holdResult(PaymentAttemptRecord attempt, PaymentView result) {
        return switch (result.status()) {
            case HOLD_PENDING -> transition(
                    attempt, PaymentStatus.HOLD_PENDING, null, null);
            case HELD -> transition(
                    attempt, PaymentStatus.AUTHORIZATION_PENDING, result.ledgerHoldId(), null);
            case FAILED -> transition(attempt, PaymentStatus.FAILED, null, null);
            default -> Mono.error(new IllegalStateException("Unexpected hold status: " + result.status()));
        };
    }

    private Mono<Void> postingResult(PaymentAttemptRecord attempt, PaymentView result) {
        return switch (result.status()) {
            case POST_PENDING, SUCCEEDED ->
                    transition(attempt, result.status(), result.ledgerHoldId(), result.ledgerTxnId());
            default -> Mono.error(new IllegalStateException("Unexpected post status: " + result.status()));
        };
    }

    private Mono<Void> reversalResult(PaymentAttemptRecord attempt, PaymentView result) {
        PaymentStatus next = switch (result.status()) {
            case RELEASE_PENDING -> PaymentStatus.REVERSAL_PENDING;
            // Transaction service reports a completed release as FAILED for its own saga.
            case FAILED -> PaymentStatus.REVERSED;
            default -> null;
        };
        if (next == null) {
            return Mono.error(new IllegalStateException("Unexpected release status: " + result.status()));
        }
        return transition(attempt, next, result.ledgerHoldId(), result.ledgerTxnId());
    }

    private Mono<Void> transition(PaymentAttemptRecord attempt, PaymentStatus next, String hold, String ledger) {
        return transitionAndReply(attempt, next, hold, ledger).then();
    }

    private Mono<Boolean> transitionAndReply(PaymentAttemptRecord attempt, PaymentStatus next, String hold, String ledger) {
        String id = attempt.command().orderId();
        long paymentWorkerSagaVersion = attempt.version() + 1;
        // Each accepted saga transition and its reply are one local atomic write.
        // Emit the claim only after commit, before allowing any external partner call.
        return repository.transition(id, attempt.status(), attempt.version(), next, hold, ledger)
                .flatMap(changed -> !changed ? Mono.just(false)
                        : outbox.append(PaymentWorkerOutboxMessage.of(mapper, UUID.randomUUID().toString(), id, replyTopic,
                        "PaymentWorkerExecuted", new PaymentWorkerExecuted(id, paymentWorkerSagaVersion,
                                wireState(next), hold, ledger, attempt.command().sagaStepFail()),
                        paymentWorkerSagaVersion)).thenReturn(true))
                .as(tx::transactional);
    }

    /**
     * The wire vocabulary is a small progressive set; the worker's internal enum mixes in
     * transaction-service response states, so each emitted transition is mapped explicitly.
     */
    private PaymentWorkerSagaState wireState(PaymentStatus status) {
        return switch (status) {
            case HOLD_PENDING -> PaymentWorkerSagaState.HOLDING;
            case AUTHORIZATION_PENDING -> PaymentWorkerSagaState.AUTHORIZING;
            case AUTHORIZED -> PaymentWorkerSagaState.AUTHORIZED;
            case CAPTURE_PENDING -> PaymentWorkerSagaState.CAPTURING;
            case CAPTURED -> PaymentWorkerSagaState.CAPTURED;
            case POST_PENDING -> PaymentWorkerSagaState.POSTING;
            case SUCCEEDED -> PaymentWorkerSagaState.SUCCEEDED;
            case REVERSAL_PENDING -> PaymentWorkerSagaState.REVERSING;
            case REVERSED -> PaymentWorkerSagaState.REVERSED;
            case FAILED -> PaymentWorkerSagaState.FAILED;
            default -> throw new IllegalStateException("Worker state without a wire form: " + status);
        };
    }
}
