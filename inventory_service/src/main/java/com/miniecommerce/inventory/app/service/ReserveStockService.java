package com.miniecommerce.inventory.app.service;

import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.inventory.domain.InventoryFlowPojo.ReserveStockCommand;
import com.miniecommerce.inventory.app.port.outbound.stock.StockReservationRepositoryPort;
import com.miniecommerce.inventory.domain.StockReservation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class ReserveStockService {
    private final StockReservationRepositoryPort reservations;
    private final TransactionalOperator transactions;

    public ReserveStockService(
            StockReservationRepositoryPort reservations,
            @Qualifier("inventoryTransactions") TransactionalOperator inventoryTransactions) {
        this.reservations = reservations;
        this.transactions = inventoryTransactions;
    }

    public static Map<Long, Integer> normalizedItems(ReserveStockCommand command) {
        if (command.schemaVersion() != 1
                || command.messageId() == null
                || command.messageId().isBlank()
                || command.messageId().length() > 64
                || command.orderId() == null
                || command.orderId().isBlank()
                || command.orderId().length() > 64
                || command.items() == null
                || command.items().isEmpty()) {
            throw new IllegalArgumentException("Invalid ReserveStockCommand command");
        }
        Map<Long, Integer> items = new TreeMap<>();
        for (var item : command.items()) {
            if (item == null || item.phoneId() <= 0 || item.quantity() <= 0)
                throw new IllegalArgumentException("Invalid stock item");
            items.merge(item.phoneId(), item.quantity(), Math::addExact);
        }
        return items;
    }

    public static String fingerprint(ReserveStockCommand command) {
        String canonical = command.orderId() + ":" + normalizedItems(command);
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @FlowStep(
            flow = "place_order",
            id = "inventory.reserve",
            next = {
                    @FlowNext(
                            step = "order.prepare_payment",
                            via = FlowTransport.HTTP,
                            when = "Reservation status is RESERVED; returned in the HTTP response"),
                    @FlowNext(
                            step = "order.reject_stock",
                            via = FlowTransport.HTTP,
                            when = "Reservation status is REJECTED; returned in the HTTP response")
            })
    public Mono<String> reserve(ReserveStockCommand command) {
        return Mono.defer(
                        () -> {
                            Map<Long, Integer> items = normalizedItems(command);
                            String fingerprint = fingerprint(command);
                            return reservations
                                    .insertProcessingIfAbsent(command.orderId(), command.messageId(), fingerprint)
                                    .flatMap(
                                            inserted ->
                                                    inserted
                                                            ? reserveNew(command.orderId(), items)
                                                            : existing(command.orderId(), fingerprint));
                        })
                .as(transactions::transactional);
    }

    private Mono<String> existing(String orderId, String fingerprint) {
        return reservations
                .findById(orderId)
                .map(
                        reservation -> {
                            if (!fingerprint.equals(reservation.fingerprint()))
                                throw new IllegalArgumentException("Idempotency key reused with different items");
                            return reservation.status();
                        });
    }

    private Mono<String> reserveNew(String orderId, Map<Long, Integer> items) {
        // Lock in numeric ID order to avoid deadlocks. Validate every item before changing any stock.
        return Flux.fromIterable(items.entrySet())
                .concatMap(item -> reservations.lockAvailablePhone(item.getKey(), item.getValue()))
                .collectList()
                .flatMap(
                        available -> {
                            if (available.contains(false)) return finish(orderId, StockReservation.REJECTED);
                            return Flux.fromIterable(items.entrySet())
                                    .concatMap(
                                            item ->
                                                    reservations
                                                            .deductStock(item.getKey(), item.getValue())
                                                            .flatMap(
                                                                    updated -> {
                                                                        if (!updated)
                                                                            return Mono.error(
                                                                                    new IllegalStateException("Stock update failed"));
                                                                        return reservations.addReservationItem(
                                                                                orderId, item.getKey(), item.getValue());
                                                                    }))
                                    .then(finish(orderId, StockReservation.RESERVED));
                        });
    }

    private Mono<String> finish(String orderId, String status) {
        return reservations.updateStatus(orderId, status).thenReturn(status);
    }
}
