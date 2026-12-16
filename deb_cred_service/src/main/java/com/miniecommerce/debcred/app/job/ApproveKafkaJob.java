package com.miniecommerce.debcred.app.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import com.miniecommerce.debcred.domain.event.BalanceUpdateCommand;

import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
@KeyTakeWay(type = KeyTakeWayType.FLOW,
        message = "Mode kafka (default): approve commits QUEUED first, then ApproveKafkaJob publishes each entry directly to Kafka. No outbox row is written; a failed publish stays on the import error and leaves the entry QUEUED for retry.")
public class ApproveKafkaJob implements ApprovalJob {
    private final ApprovalJobSupport support;
    private final int batchSize;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String topic;

    public ApproveKafkaJob(ApprovalJobSupport support,
                           KafkaTemplate<String, String> kafka, ObjectMapper mapper,
                           @Value("${app.kafka.topics.execute-command}") String topic,
                           @Value("${app.approval.batch-size:100}") int batchSize) {
        if (batchSize < 1 || batchSize > 200) throw new IllegalArgumentException("Approval batch size must be 1..200");
        this.support = support;
        this.batchSize = batchSize;
        this.kafka = kafka;
        this.mapper = mapper;
        this.topic = topic;
    }

    @Override
    public String supportedMode() {
        return "kafka";
    }

    @Override
    @FlowStep(flow = "balance_update_approval", id = "debcred.approve.kafka_direct",
            next = @FlowNext(step = "debcred.worker.apply", via = FlowTransport.KAFKA,
                    when = "mode=kafka; publish runs after the QUEUED transaction commits"))
    public BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command) {
        return support.runApproval(command, batchSize, ignored -> {}, this::publishToKafka,
                "Balance updates published to Kafka");
    }

    private void publishToKafka(List<BalanceUpdateEntry> queued) {
        for (var entry : queued) {
            var message = BalanceUpdateCommand.of(entry.getImportId(), entry.getId(),
                    entry.getAccountId(), entry.getDirection().name(), entry.getAmount(), entry.getCurrency());
            try {
                kafka.send(topic, entry.getId().toString(), mapper.writeValueAsString(message))
                        .get(15, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Kafka publication interrupted", error);
            } catch (Exception error) {
                throw new IllegalStateException("Cannot publish queued entry " + entry.getId()
                        + "; delivery needs retry", error);
            }
        }
    }
}
