package com.miniecommerce.debcredworker.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.debcredworker.app.port.inbound.ApplyBalanceUpdateUseCase;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Case 2 (app.worker.mode=kafka): consumes one execute command per approved coordinator entry.
 * The worker keys idempotency on the business entry id, so partition rebalances and redelivery
 * are safe.
 */
@Component
@ConditionalOnProperty(name = "app.worker.mode", havingValue = "kafka")
public class BalanceUpdateCommandListener {
    private static final Logger log = LoggerFactory.getLogger(BalanceUpdateCommandListener.class);

    private final ObjectMapper mapper;
    private final ApplyBalanceUpdateUseCase worker;

    public BalanceUpdateCommandListener(ObjectMapper mapper, ApplyBalanceUpdateUseCase worker) {
        this.mapper = mapper;
        this.worker = worker;
    }

    @KafkaListener(
            topics = "${app.kafka.topics.execute-command}",
            groupId = "${spring.kafka.consumer.group-id}",
            concurrency = "3")
    public void handle(String payload) {
        BalanceUpdateCommand command;
        try {
            command = mapper.readValue(payload, BalanceUpdateCommand.class);
        } catch (Exception error) {
            // A malformed payload cannot be fixed by redelivery; log and let the offset commit.
            log.error("Dropping unreadable balance update command: {}", payload, error);
            return;
        }
        worker.apply(command);
    }
}
