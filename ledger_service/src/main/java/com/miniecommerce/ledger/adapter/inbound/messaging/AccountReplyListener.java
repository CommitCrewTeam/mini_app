package com.miniecommerce.ledger.adapter.inbound.messaging;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.payment.AccountReply;
import com.miniecommerce.common.payment.AccountBalanceOpened;
import com.miniecommerce.ledger.app.service.LedgerService;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Component
public class AccountReplyListener {
    private final ObjectMapper mapper;
    private final LedgerService service;
    public AccountReplyListener(ObjectMapper mapper, LedgerService service) { this.mapper = mapper; this.service = service; }

    @KafkaListener(topics = "${app.kafka.topics.account-replies}")
    public void reply(String payload) throws JsonProcessingException {
        // Kafka consumer thread waits for DB commit before acknowledging; never an HTTP event loop.
        service.onReply(mapper.readValue(payload, AccountReply.class)).block();
    }
    @KafkaListener(topics = "${app.kafka.topics.account-balance-opened}")
    public void openingBalance(String payload) throws JsonProcessingException {
        service.onOpeningBalance(mapper.readValue(payload, AccountBalanceOpened.class)).block();
    }
}
