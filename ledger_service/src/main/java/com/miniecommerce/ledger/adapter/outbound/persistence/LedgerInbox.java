package com.miniecommerce.ledger.adapter.outbound.persistence;

import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;
import java.util.function.Supplier;

@Repository
public class LedgerInbox {
    private final DatabaseClient db;
    public LedgerInbox(DatabaseClient db) { this.db = db; }

    /** Called inside the same reactive transaction as the journal and saga transition. */
    public Mono<Void> consume(String messageId, String operationKey, String fingerprint, Supplier<Mono<Void>> work) {
        return db.sql("""
                INSERT INTO ledger_inbox (message_id,operation_key,payload) VALUES (:id,:key,:payload)
                ON CONFLICT DO NOTHING
                """).bind("id", messageId).bind("key", operationKey).bind("payload", fingerprint).fetch().rowsUpdated()
                .flatMap(inserted -> inserted == 1 ? Mono.defer(work) : db.sql("""
                        SELECT payload FROM ledger_inbox WHERE message_id=:id OR operation_key=:key
                        """).bind("id", messageId).bind("key", operationKey).map((r, m) -> r.get("payload", String.class))
                        .all().collectList().flatMap(payloads -> {
                            if (payloads.isEmpty() || payloads.stream().anyMatch(value -> !value.equals(fingerprint)))
                                return Mono.error(new IllegalArgumentException("Ledger inbox idempotency conflict"));
                            return Mono.empty();
                        }));
    }
}
