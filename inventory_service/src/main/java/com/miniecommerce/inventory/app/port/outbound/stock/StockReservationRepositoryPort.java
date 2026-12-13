package com.miniecommerce.inventory.app.port.outbound.stock;

import com.miniecommerce.inventory.domain.InventoryFlowPojo.ReservationItem;
import com.miniecommerce.inventory.domain.StockReservation;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface StockReservationRepositoryPort {

    /**
     * Inserts a PROCESSING row; false means the order already has a reservation.
     */
    Mono<Boolean> insertProcessingIfAbsent(String orderId, String messageId, String fingerprint);

    Mono<StockReservation> findById(String orderId);

    /**
     * Locks the phone row and reports whether it is active and has enough stock.
     */
    Mono<Boolean> lockAvailablePhone(long phoneId, int quantity);

    /**
     * Atomically deducts stock; false means the row was changed by a competing reservation.
     */
    Mono<Boolean> deductStock(long phoneId, int quantity);

    Mono<Void> addReservationItem(String orderId, long phoneId, int quantity);

    Mono<Void> updateStatus(String orderId, String status);

    /**
     * Moves the reservation only when it is still in {@code expectedStatus}.
     */
    Mono<Boolean> transitionStatus(String orderId, String expectedStatus, String nextStatus);

    /**
     * Stock lines of a reservation, ordered by phone id.
     */
    Flux<ReservationItem> findItems(String orderId);

    /**
     * Adds stock back for one phone; false means the phone row was not found.
     */
    Mono<Boolean> restockPhone(long phoneId, int quantity);
}
