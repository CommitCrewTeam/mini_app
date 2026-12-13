package com.miniecommerce.debcred.app.job;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import com.miniecommerce.debcred.domain.event.BalanceUpdateCommand;

import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Component
public class ApproveKafkaJob implements ApprovalJob {
    private static final Logger log = LoggerFactory.getLogger(ApproveKafkaJob.class);
    private final ApprovalJobSupport support;
    private final int batchSize;
    private final KafkaTemplate<String, String> kafka;
    private final ObjectMapper mapper;
    private final String topic;

    public ApproveKafkaJob(ApprovalJobSupport support,
                           KafkaTemplate<String, String> kafka, ObjectMapper mapper,
                           @Value("${app.kafka.topics.execute-command}") String topic,
                           @Value("${app.approval.batch-size:200}") int batchSize) {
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
    public BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command) {
        var context = support.startApproval(command);
        // Spring Batch steps must not own the database transaction; TransactionRunner does.
        var job = support.createApprovalJob(context, "Kafka", batchSize,
                new ResourcelessTransactionManager(), rows -> {
                    // Persist queued entries before publishing their commands.
                    var queued = support.queueApprovedEntries(rows, context);
                    for (BalanceUpdateEntry entry : queued) {
                        try {
                            var update = BalanceUpdateCommand.of(entry.getImportId(), entry.getId(),
                                    entry.getAccountId(), entry.getDirection().name(), entry.getAmount(), entry.getCurrency());
                            kafka.send(topic, entry.getId().toString(), mapper.writeValueAsString(update))
                                    .get(15, TimeUnit.SECONDS);
                        } catch (InterruptedException error) {
                            Thread.currentThread().interrupt();
                            throw new IllegalStateException("Kafka publication interrupted", error);
                        } catch (Exception error) {
                            context.failure = "Entries are queued in DB but some Kafka publications failed; delivery needs retry";
                            log.warn("Cannot publish queued entry {}", entry.getId(), error);
                        }
                    }
                });
        return support.executeApprovalJob(job, context, "Balance updates published to Kafka");
    }
}
