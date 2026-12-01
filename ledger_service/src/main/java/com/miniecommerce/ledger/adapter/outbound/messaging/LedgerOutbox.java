package com.miniecommerce.ledger.adapter.outbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import reactor.core.publisher.Mono;

@Component
public class LedgerOutbox {
    private final DatabaseClient db;
    private final ObjectMapper mapper;
    public LedgerOutbox(DatabaseClient db, ObjectMapper mapper) { this.db = db; this.mapper = mapper; }

    @Transactional(propagation = Propagation.MANDATORY)
    public Mono<Void> append(String id, String aggregate, String topic, Object event) {
        return Mono.defer(() -> {
            try {
                return db.sql("INSERT INTO ledger_outbox (id,aggregate_id,topic,payload) VALUES (:id,:aggregate,:topic,:payload)")
                        .bind("id", id).bind("aggregate", aggregate).bind("topic", topic)
                        .bind("payload", mapper.writeValueAsString(event)).fetch().rowsUpdated().then();
            } catch (JsonProcessingException error) {
                return Mono.error(new IllegalArgumentException("Cannot serialize ledger command", error));
            }
        });
    }
}
