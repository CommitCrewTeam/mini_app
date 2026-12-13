package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentCommand;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.PaymentStatus;
import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.mapper.PaymentAttemptPersistenceMapper;
import com.miniecommerce.paymentworker.app.port.outbound.persistence.PaymentAttemptRepositoryPort;
import com.miniecommerce.paymentworker.domain.PaymentAttemptRecord;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class PaymentAttemptRepositoryAdapter implements PaymentAttemptRepositoryPort {

    private final PaymentAttemptReactiveRepository repository;
    private final PaymentAttemptPersistenceMapper mapper;

    public PaymentAttemptRepositoryAdapter(
            PaymentAttemptReactiveRepository repository, PaymentAttemptPersistenceMapper mapper) {
        this.repository = repository;
        this.mapper = mapper;
    }

    @Override
    public Mono<Boolean> transition(String id, PaymentStatus expected, long expectedVersion, PaymentStatus next, String hold, String txn) {
        return repository.transition(id, expected.name(), expectedVersion, next.name(), hold, txn).map(count -> count == 1);
    }

    @Override
    public Mono<PaymentAttemptRecord> createIfAbsent(
            PaymentCommand command, PaymentStatus initial) {
        return repository
                .insertIfAbsent(
                        command.orderId(),
                        command.sourceAccount(),
                        command.amount(),
                        command.currency(),
                        initial.name(), SagaStepFail.toNames(command.sagaStepFail()))
                .then(findByOrderId(command.orderId()))
                .flatMap(row -> samePayload(row, command));
    }

    private Mono<PaymentAttemptRecord> samePayload(
            PaymentAttemptRecord row, PaymentCommand command) {
        return row.command().equals(command)
                ? Mono.just(row)
                : Mono.error(
                new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency payload conflict"));
    }

    @Override
    public Mono<PaymentAttemptRecord> findByOrderId(String id) {
        return repository.findById(id).map(mapper::toDomain);
    }

    @Override
    public Flux<PaymentAttemptRecord> findUnfinishedPaymentAttempts() {
        return repository.findUnfinished().map(mapper::toDomain);
    }

    @Override
    public Mono<Void> markForRetry(String id) {
        return repository.markForRetry(id);
    }
}
