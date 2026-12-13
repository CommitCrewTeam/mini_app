package com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.inventory.adapter.outbound.persistence.r2dbc.mapper.StockReservationPersistenceMapper;
import com.miniecommerce.inventory.app.port.outbound.stock.StockReservationRepositoryPort;
import com.miniecommerce.inventory.domain.InventoryFlowPojo.ReservationItem;
import com.miniecommerce.inventory.domain.StockReservation;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class StockReservationRepositoryAdapter implements StockReservationRepositoryPort {

    private final StockReservationReactiveRepository reservations;
    private final PhoneReactiveRepository phones;
    private final StockReservationPersistenceMapper mapper;

    public StockReservationRepositoryAdapter(
            StockReservationReactiveRepository reservations,
            PhoneReactiveRepository phones,
            StockReservationPersistenceMapper mapper) {
        this.reservations = reservations;
        this.phones = phones;
        this.mapper = mapper;
    }

    @Override
    public Mono<Boolean> insertProcessingIfAbsent(
            String orderId, String messageId, String fingerprint) {
        return reservations.insertIfAbsent(orderId, messageId, fingerprint).hasElement();
    }

    @Override
    public Mono<StockReservation> findById(String orderId) {
        return reservations.findById(orderId).map(mapper::toDomain);
    }

    @Override
    public Mono<Boolean> lockAvailablePhone(long phoneId, int quantity) {
        return phones.lockAvailable(phoneId, quantity).hasElement();
    }

    @Override
    public Mono<Boolean> deductStock(long phoneId, int quantity) {
        return phones.deductStock(phoneId, quantity).map(updated -> updated != null && updated == 1);
    }

    @Override
    public Mono<Void> addReservationItem(String orderId, long phoneId, int quantity) {
        return reservations.addItem(orderId, phoneId, quantity);
    }

    @Override
    public Mono<Void> updateStatus(String orderId, String status) {
        return reservations.updateStatus(orderId, status);
    }

    @Override
    public Mono<Boolean> transitionStatus(String orderId, String expectedStatus, String nextStatus) {
        return reservations.updateStatusIf(orderId, expectedStatus, nextStatus)
                .map(updated -> updated != null && updated > 0);
    }

    @Override
    public Flux<ReservationItem> findItems(String orderId) {
        return reservations
                .findItems(orderId)
                .map(item -> new ReservationItem(item.phoneId(), item.quantity()));
    }

    @Override
    public Mono<Boolean> restockPhone(long phoneId, int quantity) {
        return phones.restock(phoneId, quantity).map(updated -> updated != null && updated > 0);
    }
}
