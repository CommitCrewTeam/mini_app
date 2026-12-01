package com.miniecommerce.auth.adapter.inbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.auth.app.service.AccountSagaService;
import com.miniecommerce.common.payment.AccountCommand;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class AccountCommandListener {
    private final ObjectMapper mapper;
    private final AccountSagaService service;
    public AccountCommandListener(ObjectMapper mapper, AccountSagaService service) {
        this.mapper = mapper; this.service = service;
    }
    @KafkaListener(topics = "${app.kafka.topics.account-commands}")
    public void receive(String payload) throws JsonProcessingException {
        // Acknowledge only after inbox + balances + reply outbox have committed.
        service.handle(mapper.readValue(payload, AccountCommand.class));
    }
}
