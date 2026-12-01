package com.miniecommerce.transaction.adapter.outbound.persistence.r2dbc;
import com.miniecommerce.transaction.domain.PaymentRecord;
import com.miniecommerce.transaction.app.port.outbound.PaymentRepositoryPort;
import com.miniecommerce.common.payment.*;
import org.springframework.stereotype.Repository;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.*;
import java.util.UUID;
@Repository
public class PaymentRepositoryAdapter implements PaymentRepositoryPort {
    private final DatabaseClient db;
    public PaymentRepositoryAdapter(DatabaseClient db) { this.db = db; }
    public Mono<PaymentRecord> create(PaymentCommand c, PaymentStatus initial) {
        return db.sql("INSERT INTO payment_transaction (id,source_account,amount,currency,status) VALUES (:id,:source,:amount,:currency,:status) ON CONFLICT (id) DO NOTHING")
            .bind("id", c.orderId()).bind("source", c.sourceAccount()).bind("amount", c.amount())
            .bind("currency", c.currency()).bind("status", initial.name()).fetch().rowsUpdated()
            .then(find(c.orderId())).flatMap(row -> row.command().equals(c) ? Mono.just(row)
                : Mono.error(new ResponseStatusException(HttpStatus.CONFLICT, "Idempotency payload conflict")));
    }
    public Mono<PaymentRecord> find(String id) {
        return db.sql("SELECT * FROM payment_transaction WHERE id=:id").bind("id",id).map(this::map).one();
    }
    public Flux<PaymentRecord> pending() {
        return db.sql("SELECT * FROM payment_transaction WHERE status NOT IN ('SUCCEEDED','FAILED') ORDER BY updated_at LIMIT 50")
            .map(this::map).all();
    }
    private PaymentRecord map(io.r2dbc.spi.Row row, io.r2dbc.spi.RowMetadata metadata) {
        return new PaymentRecord(new PaymentCommand(row.get("id",String.class),row.get("source_account",UUID.class),
            row.get("amount",Long.class),row.get("currency",String.class)), PaymentStatus.valueOf(row.get("status",String.class)),
            row.get("hold_id",String.class),row.get("ledger_txn_id",String.class));
    }
    public Mono<Void> update(String id, PaymentStatus status, String hold, String txn) {
        return db.sql("UPDATE payment_transaction SET status=:status,hold_id=:hold,ledger_txn_id=:txn,updated_at=CURRENT_TIMESTAMP WHERE id=:id AND status NOT IN ('SUCCEEDED','FAILED')")
            .bind("id",id).bind("status",status.name()).bind("hold",hold == null ? "" : hold)
            .bind("txn",txn == null ? "" : txn).fetch().rowsUpdated().then();
    }
    public Mono<Void> defer(String id) {
        return db.sql("UPDATE payment_transaction SET updated_at=CURRENT_TIMESTAMP WHERE id=:id")
            .bind("id",id).fetch().rowsUpdated().then();
    }
}
