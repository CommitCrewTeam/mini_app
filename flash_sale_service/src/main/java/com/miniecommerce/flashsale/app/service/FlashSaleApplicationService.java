package com.miniecommerce.flashsale.app.service;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.flashsale.app.command.BuyFlashSaleCommand;
import com.miniecommerce.flashsale.app.port.inbound.FlashSaleUseCase;
import com.miniecommerce.flashsale.app.port.outbound.FlashSaleOrderPort;
import com.miniecommerce.flashsale.app.port.outbound.FlashSaleRepositoryPort;
import com.miniecommerce.flashsale.domain.Campaign;
import com.miniecommerce.flashsale.domain.Reservation;
import java.time.Duration;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

@Service
public class FlashSaleApplicationService implements FlashSaleUseCase {
    private final FlashSaleRepositoryPort repository;
    private final FlashSaleOrderPort orders;
    private final TransactionalOperator transactions;
    private final Duration holdTtl;

    public FlashSaleApplicationService(FlashSaleRepositoryPort repository, FlashSaleOrderPort orders,
            TransactionalOperator transactions, @Value("${app.flash-sale.hold-ttl:5m}") Duration holdTtl) {
        if (holdTtl.isZero() || holdTtl.isNegative()) throw new IllegalArgumentException("hold-ttl must be positive");
        this.repository = repository;
        this.orders = orders;
        this.transactions = transactions;
        this.holdTtl = holdTtl;
    }

    public Mono<Campaign> create(Campaign campaign) {
        return repository.create(campaign);
    }

    public Mono<Campaign> campaign(UUID id) {
        return repository.campaign(id, false).switchIfEmpty(notFound());
    }

    public Mono<Reservation> reservation(UUID id, long customerId) {
        return repository.find(id).filter(value -> value.customerId() == customerId).switchIfEmpty(notFound());
    }

    public Mono<Reservation> buy(BuyFlashSaleCommand command) {
        // All admissions for a campaign lock the same row. Quota and per-customer checks therefore
        // see earlier committed admissions, including orders whose remote outcome is still unknown.
        return repository.campaign(command.campaignId(), true).switchIfEmpty(notFound())
                .flatMap(campaign -> repository.findByKey(command.customerId(), command.requestKey())
                        .flatMap(existing -> replay(existing, command))
                        .switchIfEmpty(Mono.defer(() -> reserve(campaign, command))))
                .as(transactions::transactional)
                // Cross-campaign reuse can race on the unique customer/key constraint. Read only
                // after the failed transaction has rolled back, never inside an aborted transaction.
                .onErrorResume(DuplicateKeyException.class, error ->
                        repository.findByKey(command.customerId(), command.requestKey())
                                .switchIfEmpty(Mono.error(error)).flatMap(existing -> replay(existing, command)))
                .flatMap(this::process);
    }

    private Mono<Reservation> reserve(Campaign campaign, BuyFlashSaleCommand command) {
        return repository.used(campaign.id(), null)
                .flatMap(used -> repository.used(campaign.id(), command.customerId())
                        .flatMap(customerUsed -> repository.databaseTime().flatMap(now -> {
                            campaign.checkAvailability(now, command.quantity(), used, customerUsed);
                            return repository.insert(new Reservation(UUID.randomUUID(), campaign.id(),
                                    command.customerId(), command.requestKey(), campaign.phoneId(), command.quantity(),
                                    campaign.unitPrice(), Reservation.Status.HELD, null, now.plus(holdTtl), null));
                        })));
    }

    private Mono<Reservation> replay(Reservation existing, BuyFlashSaleCommand command) {
        if (!existing.campaignId().equals(command.campaignId()) || existing.quantity() != command.quantity()) {
            return Mono.error(new AppException(ErrorCode.CONFLICT, "Idempotency-Key reused with different checkout"));
        }
        return Mono.just(existing);
    }

    private Mono<Reservation> process(Reservation reservation) {
        if (reservation.terminal()) return Mono.just(reservation);
        // The durable PROCESSING fence is committed before HTTP. Only unstarted HELD reservations
        // may expire. Once dispatched, an uncertain payment must never cause quota to be returned.
        return repository.begin(reservation.id())
                .flatMap(started -> started.terminal() ? Mono.just(started) :
                        orders.placeOrResume(started)
                                .flatMap(order -> repository.recordOrder(started.id(), order.id(), order.status()))
                                .then(repository.find(started.id()))
                                .onErrorResume(error -> repository.retryLater(started.id(), error.getMessage())
                                        .then(repository.find(started.id()))));
    }

    public Mono<Void> recover() {
        return repository.due(50)
                .concatMap(id -> repository.find(id).flatMap(this::process))
                .then();
    }

    private static <T> Mono<T> notFound() {
        return Mono.error(new AppException(ErrorCode.NOT_FOUND, "Flash sale resource not found"));
    }
}
