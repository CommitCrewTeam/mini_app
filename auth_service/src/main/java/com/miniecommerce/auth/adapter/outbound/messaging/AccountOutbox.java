package com.miniecommerce.auth.adapter.outbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class AccountOutbox {
    private final JdbcTemplate db;
    private final ObjectMapper mapper;

    public AccountOutbox(JdbcTemplate db, ObjectMapper mapper) { this.db = db; this.mapper = mapper; }

    @Transactional(propagation = Propagation.MANDATORY)
    public void append(String id, String aggregate, String topic, Object event) {
        try {
            db.update("INSERT INTO account_outbox (id,aggregate_id,topic,payload) VALUES (?,?,?,?)",
                    id, aggregate, topic, mapper.writeValueAsString(event));
        } catch (JsonProcessingException error) {
            throw new IllegalArgumentException("Cannot serialize account event", error);
        }
    }
}
