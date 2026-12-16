package com.miniecommerce.debcred.adapter.outbound.messaging;

import com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateOutboxJdbcRepository;
import com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateOutboxJdbcRepository.Message;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class BalanceUpdateOutboxRelayTest {
    private final BalanceUpdateOutboxJdbcRepository outbox = mock(BalanceUpdateOutboxJdbcRepository.class);
    @SuppressWarnings("unchecked")
    private final KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
    private final BalanceUpdateOutboxRelay relay = new BalanceUpdateOutboxRelay(outbox, kafka);
    private final Message first = new Message(1, "commands", "one", 0);
    private final Message second = new Message(2, "commands", "two", 0);

    @Test
    void sendsEntireBatchBeforeAwaitingAcknowledgements() {
        when(outbox.claimPendingBatch(100)).thenReturn(List.of(first, second));
        var firstAck = new CompletableFuture<SendResult<String, String>>();
        when(kafka.send("commands", "1", "one")).thenReturn(firstAck);
        when(kafka.send("commands", "2", "two")).thenAnswer(call -> {
            verify(outbox, never()).markPublished(anyLong());
            firstAck.complete(null);
            return CompletableFuture.completedFuture(null);
        });
        relay.publishPending();
        verify(outbox).markPublished(1);
        verify(outbox).markPublished(2);
        verify(outbox, never()).markForRetry(any(), any());
    }

    @Test
    void failedAckStaysRetryableWhileOtherMessagesArePublished() {
        when(outbox.claimPendingBatch(100)).thenReturn(List.of(first, second));
        when(kafka.send("commands", "1", "one")).thenReturn(
                CompletableFuture.failedFuture(new IllegalStateException("Kafka offline")));
        when(kafka.send("commands", "2", "two")).thenReturn(CompletableFuture.completedFuture(null));
        relay.publishPending();
        verify(outbox).markForRetry(eq(first), any());
        verify(outbox, never()).markPublished(1);
        verify(outbox).markPublished(2);
    }

    @Test
    void synchronousFailureLeavesUnsentRowsPending() {
        when(outbox.claimPendingBatch(100)).thenReturn(List.of(first, second));
        when(kafka.send("commands", "1", "one")).thenThrow(new IllegalStateException("No metadata"));
        relay.publishPending();
        verify(outbox).markForRetry(eq(first), any());
        verify(kafka, never()).send("commands", "2", "two");
        verify(outbox, never()).markPublished(anyLong());
    }

    @Test
    void databaseFailureAfterAckPropagatesForTransactionRollback() {
        when(outbox.claimPendingBatch(100)).thenReturn(List.of(first));
        when(kafka.send("commands", "1", "one")).thenReturn(CompletableFuture.completedFuture(null));
        doThrow(new IllegalStateException("DB unavailable")).when(outbox).markPublished(1);
        assertThrows(IllegalStateException.class, relay::publishPending);
        verify(outbox, never()).markForRetry(any(), any());
    }
}
