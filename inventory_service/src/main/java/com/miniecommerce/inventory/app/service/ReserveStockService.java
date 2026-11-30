package com.miniecommerce.inventory.app.service;

import com.miniecommerce.common.messaging.ReserveStock;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.TreeMap;

@Service
public class ReserveStockService {
    private final DatabaseClient db;
    private final TransactionalOperator transactions;

    public ReserveStockService(DatabaseClient db, TransactionalOperator inventoryTransactions) {
        this.db = db;
        this.transactions = inventoryTransactions;
    }

    public static Map<Long, Integer> normalizedItems(ReserveStock command) {
        if (command.schemaVersion() != 1 || command.messageId() == null || command.messageId().isBlank()
                || command.messageId().length() > 64 || command.orderId() == null || command.orderId().isBlank()
                || command.orderId().length() > 64 || command.items() == null || command.items().isEmpty()) {
            throw new IllegalArgumentException("Invalid ReserveStock command");
        }
        Map<Long, Integer> items = new TreeMap<>();
        for (var item : command.items()) {
            if (item == null || item.phoneId() <= 0 || item.quantity() <= 0)
                throw new IllegalArgumentException("Invalid stock item");
            items.merge(item.phoneId(), item.quantity(), Math::addExact);
        }
        return items;
    }

    public static String fingerprint(ReserveStock command) {
        String canonical = command.orderId() + ":" + normalizedItems(command);
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public Mono<String> reserve(ReserveStock command) {
        return Mono.defer(() -> {
            Map<Long, Integer> items = normalizedItems(command);
            String fingerprint = fingerprint(command);
            return db.sql("""
                    INSERT INTO stock_reservation(order_id, message_id, fingerprint, status)
                    VALUES (:order, :message, :fingerprint, 'PROCESSING')
                    ON CONFLICT (order_id) DO NOTHING
                    """).bind("order", command.orderId()).bind("message", command.messageId())
                    .bind("fingerprint", fingerprint).fetch().rowsUpdated()
                    .flatMap(inserted -> inserted == 0 ? existing(command.orderId(), fingerprint)
                            : reserveNew(command.orderId(), items));
        }).as(transactions::transactional);
    }

    private Mono<String> existing(String orderId, String fingerprint) {
        return db.sql("SELECT fingerprint, status FROM stock_reservation WHERE order_id = :order")
                .bind("order", orderId).map((row, metadata) -> {
                    if (!fingerprint.equals(row.get("fingerprint", String.class)))
                        throw new IllegalArgumentException("Idempotency key reused with different items");
                    return row.get("status", String.class);
                }).one();
    }

    private Mono<String> reserveNew(String orderId, Map<Long, Integer> items) {
        // Lock in numeric ID order to avoid deadlocks. Validate every item before changing any stock.
        return Flux.fromIterable(items.entrySet()).concatMap(item ->
                db.sql("SELECT stock, active FROM phone WHERE id = :id FOR UPDATE")
                        .bind("id", item.getKey()).map((row, metadata) ->
                                Boolean.TRUE.equals(row.get("active", Boolean.class))
                                        && row.get("stock", Integer.class) >= item.getValue())
                        .one().defaultIfEmpty(false))
                .collectList().flatMap(available -> {
                    if (available.contains(false)) return finish(orderId, "REJECTED");
                    return Flux.fromIterable(items.entrySet()).concatMap(item ->
                            db.sql("""
                                    UPDATE phone SET stock = stock - :quantity, version = version + 1
                                    WHERE id = :id AND stock >= :quantity AND active = true
                                    """).bind("id", item.getKey()).bind("quantity", item.getValue())
                                    .fetch().rowsUpdated().flatMap(count -> {
                                        if (count != 1) return Mono.error(new IllegalStateException("Stock update failed"));
                                        return db.sql("""
                                                INSERT INTO stock_reservation_item(order_id, phone_id, quantity)
                                                VALUES (:order, :phone, :quantity)
                                                """).bind("order", orderId).bind("phone", item.getKey())
                                                .bind("quantity", item.getValue()).fetch().rowsUpdated();
                                    }))
                            .then(finish(orderId, "RESERVED"));
                });
    }

    private Mono<String> finish(String orderId, String status) {
        return db.sql("UPDATE stock_reservation SET status = :status WHERE order_id = :order")
                .bind("order", orderId).bind("status", status).fetch().rowsUpdated().thenReturn(status);
    }
}
