package com.miniecommerce.inventory.app.service;

import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import com.miniecommerce.inventory.app.port.outbound.stock.StockReservationRepositoryPort;
import com.miniecommerce.inventory.domain.StockReservation;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * Finishes a reservation after the payment result is known.
 *
 * <p>Commit keeps the stock that was deducted at reservation time. Release adds that stock back
 * and is safe to call more than once.
 */
@Service
public class StockReservationSettlementService {
    private final StockReservationRepositoryPort reservations;
    private final TransactionalOperator transactions;

    public StockReservationSettlementService(
            StockReservationRepositoryPort reservations,
            @Qualifier("inventoryTransactions") TransactionalOperator inventoryTransactions) {
        this.reservations = reservations;
        this.transactions = inventoryTransactions;
    }

    /**
     * Marks a RESERVED stock hold as sold.
     */
    @FlowStep(flow = "place_order", id = "inventory.commit_reservation")
    public Mono<String> commit(String orderId) {
        return Mono.defer(
                        () ->
                                find(orderId)
                                        .flatMap(
                                                reservation -> {
                                                    String status = reservation.status();
                                                    if (StockReservation.COMMITTED.equals(status)) {
                                                        return Mono.just(StockReservation.COMMITTED);
                                                    }
                                                    if (StockReservation.RESERVED.equals(status)) {
                                                        return changeStatus(
                                                                orderId, StockReservation.RESERVED, StockReservation.COMMITTED);
                                                    }
                                                    return Mono.error(
                                                            conflict("Cannot commit reservation in status " + status));
                                                }))
                .as(transactions::transactional);
    }

    /**
     * Returns a RESERVED stock hold to the warehouse.
     */
    @FlowStep(flow = "place_order", id = "inventory.release_reservation")
    public Mono<String> release(String orderId) {
        return Mono.defer(
                        () ->
                                find(orderId)
                                        .flatMap(
                                                reservation -> {
                                                    String status = reservation.status();
                                                    if (StockReservation.RELEASED.equals(status)) {
                                                        return Mono.just(StockReservation.RELEASED);
                                                    }
                                                    if (StockReservation.REJECTED.equals(status)) {
                                                        // Nothing was deducted for a rejected reservation.
                                                        return Mono.just(StockReservation.REJECTED);
                                                    }
                                                    if (StockReservation.RESERVED.equals(status)) {
                                                        return releaseStock(orderId);
                                                    }
                                                    return Mono.error(
                                                            conflict("Cannot release reservation in status " + status));
                                                }))
                .as(transactions::transactional);
    }

    private Mono<String> changeStatus(String orderId, String expected, String next) {
        return reservations
                .transitionStatus(orderId, expected, next)
                .flatMap(
                        changed ->
                                changed
                                        ? Mono.just(next)
                                        : currentStatus(orderId)
                                        .flatMap(
                                                status -> {
                                                    if (next.equals(status)) {
                                                        return Mono.just(status);
                                                    }
                                                    return Mono.error(
                                                            conflict(
                                                                    "Reservation changed to " + status + " instead of " + next));
                                                }));
    }

    private Mono<String> releaseStock(String orderId) {
        return reservations
                .transitionStatus(orderId, StockReservation.RESERVED, StockReservation.RELEASED)
                .flatMap(
                        changed -> {
                            if (!changed) {
                                return currentStatus(orderId)
                                        .flatMap(
                                                status -> {
                                                    if (StockReservation.RELEASED.equals(status)) {
                                                        return Mono.just(StockReservation.RELEASED);
                                                    }
                                                    return Mono.error(
                                                            conflict("Reservation is in status " + status + ", not RESERVED"));
                                                });
                            }
                            return reservations
                                    .findItems(orderId)
                                    .collectList()
                                    .flatMap(
                                            items -> {
                                                if (items.isEmpty()) {
                                                    return Mono.error(
                                                            new IllegalStateException(
                                                                    "Reservation has no stock items: " + orderId));
                                                }
                                                return Flux.fromIterable(items)
                                                        .concatMap(
                                                                item ->
                                                                        reservations
                                                                                .restockPhone(item.phoneId(), item.quantity())
                                                                                .flatMap(
                                                                                        updated -> {
                                                                                            if (updated) {
                                                                                                return Mono.empty();
                                                                                            }
                                                                                            return Mono.error(
                                                                                                    new IllegalStateException(
                                                                                                            "Phone not found for restock: "
                                                                                                                    + item.phoneId()));
                                                                                        }))
                                                        .then(Mono.just(StockReservation.RELEASED));
                                            });
                        });
    }

    private Mono<StockReservation> find(String orderId) {
        return reservations
                .findById(orderId)
                .switchIfEmpty(
                        Mono.error(
                                new AppException(
                                        ErrorCode.NOT_FOUND, "Stock reservation not found: " + orderId)));
    }

    private Mono<String> currentStatus(String orderId) {
        return find(orderId).map(StockReservation::status);
    }

    private AppException conflict(String message) {
        return new AppException(ErrorCode.CONFLICT, message);
    }
}
