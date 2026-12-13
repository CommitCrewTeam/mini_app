package com.miniecommerce.transaction.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.PaymentCommand;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.PaymentStatus;
import com.miniecommerce.transaction.adapter.outbound.persistence.r2dbc.mapper.PaymentTransactionPersistenceMapper;
import com.miniecommerce.transaction.app.port.outbound.persistence.PaymentTransactionRepositoryPort;
import com.miniecommerce.transaction.domain.PaymentTransactionRecord;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Repository;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Mono;

@Repository
public class PaymentTransactionRepositoryAdapter
        implements PaymentTransactionRepositoryPort {

    private final PaymentTransactionReactiveRepository repository;
    private final PaymentTransactionPersistenceMapper mapper;
    private final String settlementAccount;

    public PaymentTransactionRepositoryAdapter(
            PaymentTransactionReactiveRepository repository,
            PaymentTransactionPersistenceMapper mapper,
            @Value("${app.account.settlement-account}") String settlementAccount) {
        this.repository = repository;
        this.mapper = mapper;
        this.settlementAccount = settlementAccount;
    }

    @Override
    public Mono<PaymentTransactionRecord> createIfAbsent(
            PaymentCommand command, PaymentStatus initial) {
        return findByOrderId(command.orderId())
                .switchIfEmpty(Mono.defer(() -> insert(command, initial)))
                .flatMap(row -> samePayload(row, command));
    }

    private Mono<PaymentTransactionRecord> insert(PaymentCommand command, PaymentStatus initial) {
        if (settlementAccount.isBlank())
            return Mono.error(
                    new ResponseStatusException(
                            HttpStatus.SERVICE_UNAVAILABLE, "Transaction settlement account is not configured"));
        Long settlement;
        try {
            settlement = Long.valueOf(settlementAccount);
            if (settlement <= 0) {
                throw new IllegalArgumentException("Non-positive account ID");
            }
        } catch (IllegalArgumentException invalidConfiguration) {
            return Mono.error(
                    new ResponseStatusException(
                            HttpStatus.SERVICE_UNAVAILABLE,
                            "Transaction settlement account must be a positive numeric ID"));
        }
        if (settlement.equals(command.sourceAccount()))
            return Mono.error(
                    new ResponseStatusException(
                            HttpStatus.UNPROCESSABLE_ENTITY, "Source and settlement must differ"));
        return repository
                .insertIfAbsent(
                        command.orderId(),
                        command.sourceAccount(),
                        settlement,
                        command.amount(),
                        command.currency(),
                        initial.name(), SagaStepFail.toNames(command.sagaStepFail()))
                .then(findByOrderId(command.orderId()))
                .flatMap(row -> samePayload(row, command));
    }

    private Mono<PaymentTransactionRecord> samePayload(
            PaymentTransactionRecord row, PaymentCommand command) {
        return row.command().equals(command)
                ? Mono.just(row)
                : Mono.error(
                new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency payload conflict"));
    }

    @Override
    public Mono<PaymentTransactionRecord> findByOrderId(String id) {
        return repository.findById(id).map(mapper::toDomain);
    }

    @Override
    public Mono<Void> updatePaymentState(
            String id, PaymentStatus status, String hold, String txn) {
        // A delayed HOLD response must not move a transaction back from settlement to HELD.
        return repository
                .updatePaymentState(id, status.name(), hold == null ? "" : hold, txn == null ? "" : txn)
                .then();
    }

    @Override
    public Mono<PaymentTransactionRecord> requestSettlement(String id, PaymentStatus pending) {
        return repository.requestSettlement(id, pending.name()).then(findByOrderId(id));
    }

}
