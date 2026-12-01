package com.miniecommerce.paymentworker.app.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentPartnerPort;
import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentTransactionPort;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentAttemptRepositoryPort;
import com.miniecommerce.paymentworker.domain.event.PaymentStatusChanged;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import com.miniecommerce.paymentworker.app.port.inbound.PaymentWorkerUseCase;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentWorkerOutboxRepositoryPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;
import java.time.Duration;
import java.util.UUID;

/** Owns the durable HOLD -> partner -> POST/RELEASE saga. */
@Service
public class PaymentWorkerService implements PaymentWorkerUseCase {
  private final PaymentAttemptRepositoryPort repository;
  private final PaymentPartnerPort partner;
  private final PaymentTransactionPort transaction;
  private final PaymentWorkerOutboxRepositoryPort outbox;
  private final TransactionalOperator tx;
  private final ObjectMapper mapper;
  private final String replyTopic;

  public PaymentWorkerService(PaymentAttemptRepositoryPort repository, PaymentPartnerPort partner,
      PaymentTransactionPort transaction, PaymentWorkerOutboxRepositoryPort outbox,
      TransactionalOperator tx, ObjectMapper mapper,
      @Value("${app.kafka.topics.worker-reply:payment_worker.execute_order.reply}") String replyTopic) {
    this.repository = repository;
    this.partner = partner;
    this.transaction = transaction;
    this.outbox = outbox;
    this.tx = tx;
    this.mapper = mapper;
    this.replyTopic = replyTopic;
  }

  @FlowStep(flow = "place-order", id = "worker.create")
  public Mono<PaymentView> createPaymentAttempt(PaymentCommand command) {
    return repository.createIfAbsent(command, PaymentStatus.PENDING).map(PaymentAttemptRecord::toPaymentView);
  }

  @FlowStep(flow = "place-order", id = "worker.find")
  public Mono<PaymentView> findByOrderId(String id) {
    return repository.findByOrderId(id).map(PaymentAttemptRecord::toPaymentView);
  }

  @FlowStep(flow = "place-order", id = "worker.process")
  public Mono<Void> processNextPaymentStep(PaymentAttemptRecord attempt) {
    String id = attempt.command().orderId();
    return switch (attempt.status()) {
      case PENDING -> transaction.createTransaction(attempt.command()).flatMap(result -> holdResult(attempt, result));
      // Retry HOLD itself: transaction-service no longer has a background executor.
      case HOLD_PENDING -> transaction.createTransaction(attempt.command()).flatMap(result -> holdResult(attempt, result));
      case PAYMENT_PENDING -> transitionAndReply(attempt, PaymentStatus.SENT, attempt.holdId(), attempt.ledgerTxnId())
          .flatMap(claimed -> !claimed ? Mono.empty()
              : partnerResult(new PaymentAttemptRecord(attempt.command(), PaymentStatus.SENT,
                  attempt.holdId(), attempt.ledgerTxnId(), attempt.version() + 1),
                  Mono.defer(() -> partner.submitPayment(attempt.command()))));
      // Never resubmit after an ambiguous outcome; query the same business reference.
      case SENT, UNKNOWN -> partnerResult(attempt, Mono.defer(() -> partner.queryPaymentStatus(id)));
      case POST_PENDING -> transaction.requestPosting(id).flatMap(result -> settlementResult(attempt, result, true));
      case RELEASE_PENDING -> transaction.requestRelease(id).flatMap(result -> settlementResult(attempt, result, false));
      default -> Mono.empty();
    };
  }

  private Mono<Void> holdResult(PaymentAttemptRecord attempt, PaymentView result) {
    PaymentStatus next = switch (result.status()) {
      case HOLD_PENDING -> PaymentStatus.HOLD_PENDING;
      case HELD -> PaymentStatus.PAYMENT_PENDING;
      case FAILED -> PaymentStatus.FAILED;
      default -> throw new IllegalStateException("Unexpected hold status: " + result.status());
    };
    return transition(attempt, next, result.ledgerHoldId(), result.ledgerTxnId());
  }

  private Mono<Void> partnerResult(PaymentAttemptRecord attempt, Mono<PaymentStatus> response) {
    return response.timeout(Duration.ofSeconds(5)).defaultIfEmpty(PaymentStatus.UNKNOWN)
        .onErrorReturn(PaymentStatus.UNKNOWN)
        .flatMap(status -> transition(attempt, switch (status) {
          case SUCCEEDED -> PaymentStatus.POST_PENDING;
          case FAILED -> PaymentStatus.RELEASE_PENDING;
          default -> PaymentStatus.UNKNOWN;
        }, attempt.holdId(), attempt.ledgerTxnId()));
  }

  private Mono<Void> settlementResult(PaymentAttemptRecord attempt, PaymentView result, boolean posting) {
    PaymentStatus pending = posting ? PaymentStatus.POST_PENDING : PaymentStatus.RELEASE_PENDING;
    PaymentStatus completed = posting ? PaymentStatus.SUCCEEDED : PaymentStatus.FAILED;
    if (result.status() != pending && result.status() != completed) {
      return Mono.error(new IllegalStateException("Unexpected settlement status: " + result.status()));
    }
    return transition(attempt, result.status(), result.ledgerHoldId(), result.ledgerTxnId());
  }

  private Mono<Void> transition(PaymentAttemptRecord attempt, PaymentStatus next, String hold, String ledger) {
    String id = attempt.command().orderId();
    return transitionAndReply(attempt, next, hold, ledger).then();
  }

  private Mono<Boolean> transitionAndReply(PaymentAttemptRecord attempt, PaymentStatus next, String hold, String ledger) {
    String id = attempt.command().orderId();
    long version = attempt.version() + 1;
    // Each accepted saga transition and its reply are one local atomic write.
    // Emit the claim only after commit, before allowing any external partner call.
    return repository.transition(id, attempt.status(), attempt.version(), next, hold, ledger)
        .flatMap(changed -> !changed ? Mono.just(false)
            : Mono.fromCallable(() -> mapper.writeValueAsString(new PaymentStatusChanged(id, version,
                next == PaymentStatus.PAYMENT_PENDING ? "HOLD_DONE" : next.name(),
                next.terminal() ? next.name() : next == PaymentStatus.UNKNOWN ? "UNKNOWN" : "PROCESSING",
                hold, ledger)))
                .flatMap(payload -> outbox.append(UUID.randomUUID().toString(), id, replyTopic,
                    "PaymentStatusChanged", payload, version)).thenReturn(true))
        .as(tx::transactional)
        .flux().collectList().map(results -> !results.isEmpty() && results.getFirst());
  }
}
