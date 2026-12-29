package com.miniecommerce.flashsale.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.flashsale.app.port.outbound.FlashSaleRepositoryPort;
import com.miniecommerce.flashsale.domain.Campaign;
import com.miniecommerce.flashsale.domain.Reservation;
import io.r2dbc.spi.Row;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
public class FlashSaleRepositoryAdapter implements FlashSaleRepositoryPort {
    private final DatabaseClient database;

    public FlashSaleRepositoryAdapter(DatabaseClient database) {
        this.database = database;
    }

    public Mono<Campaign> create(Campaign value) {
        return database.sql("""
                INSERT INTO flash_campaign(id, phone_id, unit_price, quota, per_customer_limit, starts_at, ends_at)
                VALUES (:id, :phone, :price, :quota, :limit, :start, :end) RETURNING *
                """)
                .bind("id", value.id()).bind("phone", value.phoneId()).bind("price", value.unitPrice())
                .bind("quota", value.quota()).bind("limit", value.perCustomerLimit())
                .bind("start", utc(value.startsAt())).bind("end", utc(value.endsAt()))
                .map((row, metadata) -> campaign(row)).one();
    }

    public Mono<Campaign> campaign(UUID id, boolean forUpdate) {
        String sql = "SELECT * FROM flash_campaign WHERE id = :id" + (forUpdate ? " FOR UPDATE" : "");
        return database.sql(sql).bind("id", id).map((row, metadata) -> campaign(row)).one();
    }

    public Mono<Instant> databaseTime() {
        // clock_timestamp evaluates after waiting for the campaign lock; transaction start time
        // could admit a queued request after the campaign has closed.
        return database.sql("SELECT clock_timestamp() AS now")
                .map((row, metadata) -> row.get("now", OffsetDateTime.class).toInstant()).one();
    }

    public Mono<Reservation> find(UUID id) {
        return database.sql("SELECT * FROM flash_reservation WHERE id = :id")
                .bind("id", id).map((row, metadata) -> reservation(row)).one();
    }

    public Mono<Reservation> findByKey(long customerId, String key) {
        return database.sql("SELECT * FROM flash_reservation WHERE customer_id = :customer AND request_key = :key")
                .bind("customer", customerId).bind("key", key).map((row, metadata) -> reservation(row)).one();
    }

    public Mono<Long> used(UUID campaignId, Long customerId) {
        var query = database.sql("""
                SELECT COALESCE(SUM(quantity), 0)::bigint AS used FROM flash_reservation
                WHERE campaign_id = :campaign AND status <> 'RELEASED'
                """ + (customerId == null ? "" : " AND customer_id = :customer"))
                .bind("campaign", campaignId);
        if (customerId != null) query = query.bind("customer", customerId);
        return query.map((row, metadata) -> row.get("used", Long.class)).one();
    }

    public Mono<Reservation> insert(Reservation value) {
        return database.sql("""
                INSERT INTO flash_reservation(id, campaign_id, customer_id, request_key, phone_id,
                    quantity, unit_price, status, expires_at)
                VALUES (:id, :campaign, :customer, :key, :phone, :quantity, :price, 'HELD', :expires)
                RETURNING *
                """)
                .bind("id", value.id()).bind("campaign", value.campaignId()).bind("customer", value.customerId())
                .bind("key", value.requestKey()).bind("phone", value.phoneId()).bind("quantity", value.quantity())
                .bind("price", value.unitPrice()).bind("expires", utc(value.expiresAt()))
                .map((row, metadata) -> reservation(row)).one();
    }

    public Mono<Reservation> begin(UUID id) {
        return database.sql("""
                UPDATE flash_reservation
                SET status = CASE WHEN status = 'HELD' AND expires_at <= clock_timestamp()
                                  THEN 'RELEASED' ELSE 'PROCESSING' END,
                    next_attempt_at = clock_timestamp() + interval '30 seconds'
                WHERE id = :id AND status IN ('HELD', 'PROCESSING') RETURNING *
                """)
                .bind("id", id).map((row, metadata) -> reservation(row)).one()
                .switchIfEmpty(Mono.defer(() -> find(id)));
    }

    public Mono<Void> recordOrder(UUID id, long orderId, String orderStatus) {
        String next = switch (orderStatus) {
            case "PAYMENT_PROCESSED", "SHIPPED" -> "COMMITTED";
            case "CANCELLED" -> "RELEASED";
            case "PENDING", "PAYMENT_PROCESSING" -> "PROCESSING";
            default -> throw new IllegalArgumentException("Unknown order status: " + orderStatus);
        };
        return database.sql("""
                UPDATE flash_reservation SET order_id = :order, status = :status, last_error = NULL,
                    next_attempt_at = clock_timestamp() + interval '10 seconds'
                WHERE id = :id AND status = 'PROCESSING' AND (order_id IS NULL OR order_id = :order)
                """)
                .bind("order", orderId).bind("status", next).bind("id", id).fetch().rowsUpdated().then();
    }

    public Mono<Void> retryLater(UUID id, String error) {
        String message = error == null ? "Order outcome unknown" : error.substring(0, Math.min(1000, error.length()));
        return database.sql("""
                UPDATE flash_reservation SET last_error = :error,
                    next_attempt_at = clock_timestamp() + interval '30 seconds'
                WHERE id = :id AND status IN ('HELD', 'PROCESSING')
                """)
                .bind("id", id).bind("error", message).fetch().rowsUpdated().then();
    }

    public Flux<UUID> due(int limit) {
        return database.sql("""
                SELECT id FROM flash_reservation WHERE status IN ('HELD','PROCESSING')
                    AND next_attempt_at <= clock_timestamp()
                ORDER BY next_attempt_at, id LIMIT :limit
                """)
                .bind("limit", limit).map((row, metadata) -> row.get("id", UUID.class)).all();
    }

    private static Campaign campaign(Row row) {
        return new Campaign(row.get("id", UUID.class), row.get("phone_id", Long.class),
                row.get("unit_price", Long.class), row.get("quota", Integer.class),
                row.get("per_customer_limit", Integer.class), instant(row, "starts_at"), instant(row, "ends_at"));
    }

    private static Reservation reservation(Row row) {
        return new Reservation(row.get("id", UUID.class), row.get("campaign_id", UUID.class),
                row.get("customer_id", Long.class), row.get("request_key", String.class),
                row.get("phone_id", Long.class), row.get("quantity", Integer.class), row.get("unit_price", Long.class),
                Reservation.Status.valueOf(row.get("status", String.class)), row.get("order_id", Long.class),
                instant(row, "expires_at"), row.get("last_error", String.class));
    }

    private static Instant instant(Row row, String column) {
        return row.get(column, OffsetDateTime.class).toInstant();
    }

    private static OffsetDateTime utc(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }
}
