package com.miniecommerce.debcredworker.adapter.inbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.debcredworker.app.port.inbound.ApplyBalanceUpdateUseCase;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Kafka/outbox modes: consumes one execute command per approved coordinator entry.
 * The worker keys idempotency on the business entry id, so partition rebalances and redelivery
 * are safe.
 */
@Component
@ConditionalOnExpression("'${app.worker.mode:off}' == 'kafka' or '${app.worker.mode:off}' == 'outbox'")
@KeyTakeWay(type = KeyTakeWayType.FLOW,
        message = "Modes kafka and outbox share this Kafka consumer: kafka receives direct publishes from ApproveKafkaJob; outbox receives relayed messages from BalanceUpdateOutboxRelay.")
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
    @FlowStep(flow = "balance_update_approval", id = "debcred.worker.kafka_consume",
            next = @FlowNext(step = "debcred.worker.apply", via = FlowTransport.LOCAL,
                    when = "mode=kafka or outbox; one execute command per message"))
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
