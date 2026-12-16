package com.miniecommerce.debcred.adapter.outbound.messaging;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateOutboxJdbcRepository;
import com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateOutboxJdbcRepository.Message;
import java.util.ArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnProperty(name = "app.worker.mode", havingValue = "outbox")
@KeyTakeWay(type = KeyTakeWayType.FLOW,
        message = "Mode outbox only: scheduled relay claims PENDING outbox rows with FOR UPDATE SKIP LOCKED, publishes to Kafka, then marks PUBLISHED or schedules retry.")
public class BalanceUpdateOutboxRelay {
    private record Pending(Message message, CompletableFuture<SendResult<String, String>> ack) {}
    private final BalanceUpdateOutboxJdbcRepository outbox;
    private final KafkaTemplate<String, String> kafka;

    public BalanceUpdateOutboxRelay(BalanceUpdateOutboxJdbcRepository outbox, KafkaTemplate<String, String> kafka) {
        this.outbox = outbox;
        this.kafka = kafka;
    }

    @Scheduled(fixedDelayString = "${app.outbox.poll-delay-ms:1000}")
    @Transactional
    @FlowStep(flow = "balance_update_approval", id = "debcred.outbox.relay",
            next = @FlowNext(step = "debcred.worker.apply", via = FlowTransport.KAFKA,
                    when = "mode=outbox; PENDING outbox rows are published in a batch"))
    public void publishPending() {
        var pending = new ArrayList<Pending>();
        for (var message : outbox.claimPendingBatch(100)) {
            try {
                // Send the batch before awaiting ACKs so the producer can batch records.
                pending.add(new Pending(message, kafka.send(message.topic(),
                        Long.toString(message.entryId()), message.payload())));
            } catch (RuntimeException error) {
                outbox.markForRetry(message, error);
                break; // Avoid repeated blocking sends when metadata/buffer is unavailable.
            }
        }
        for (var item : pending) {
            try {
                item.ack().get(15, TimeUnit.SECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Outbox relay interrupted", error);
            } catch (Exception error) {
                outbox.markForRetry(item.message(), error);
                continue;
            }
            outbox.markPublished(item.message().entryId());
        }
    }
}
