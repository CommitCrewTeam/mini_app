package com.miniecommerce.debcred.app.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.mapper.BalanceUpdateListMapper;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import com.miniecommerce.debcred.domain.enums.Direction;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Integration-style test across the real application service + domain model with mocked ports.
 * Covers both worker modes: poll (DB queue only) and kafka (direct publish, no outbox).
 */
@ExtendWith(MockitoExtension.class)
class BalanceUpdateApplicationServiceIntegrationTest {

    @Mock
    BalanceUpdateImportRepositoryPort imports;
    @Mock
    BalanceUpdateEntryRepositoryPort entries;
    @Mock
    AccountBalanceQueryPort accountBalances;
    @Mock
    BalanceUpdateListMapper listMapper;
    @Mock
    KafkaTemplate<String, String> kafkaTemplate;

    ObjectMapper mapper = new ObjectMapper();

    BalanceUpdateApplicationService pollService;
    BalanceUpdateApplicationService kafkaService;

    @BeforeEach
    void setUp() {
        pollService = new BalanceUpdateApplicationService(imports, entries, accountBalances, listMapper,
                kafkaTemplate, mapper, "poll", "deb_cred.execute.command");
        kafkaService = new BalanceUpdateApplicationService(imports, entries, accountBalances, listMapper,
                kafkaTemplate, mapper, "kafka", "deb_cred.execute.command");
    }

    @Test
    void approve_pollMode_marksQueuedAndDoesNotPublishKafka() {
        BalanceUpdateImport imp = validatedImport(10L);
        BalanceUpdateEntry entry = approvableEntry(100L, 10L, 1L, 50L, 3L);

        when(imports.findById(10L)).thenReturn(Optional.of(imp));
        when(entries.findApprovable(10L)).thenReturn(List.of(entry));
        when(accountBalances.findByAccountIds(anyList())).thenReturn(Map.of(
                1L, new AccountBalanceSnapshot(1L, 1000L, 0L, "VND", 3L, Instant.now())));

        BalanceUpdateApprovalResult result = pollService.approve(new ApproveBalanceUpdateCommand(10L, false));

        assertTrue(result.applied());
        assertEquals(1, result.queuedCount());
        assertEquals("Balance updates queued for polling", result.message());
        assertEquals(BalanceUpdateEntryStatus.QUEUED, entry.getStatus());
        assertEquals(BalanceUpdateImportStatus.APPROVE_SUCCEEDED, imp.getStatus());
        verify(kafkaTemplate, never()).send(any(), any(), any());
        verify(entries).saveAll(eq(10L), anyList());
        verify(imports).save(imp);
    }

    @Test
    void approve_kafkaMode_publishesCommandAndMarksQueued() throws Exception {
        BalanceUpdateImport imp = validatedImport(11L);
        BalanceUpdateEntry entry = approvableEntry(101L, 11L, 2L, 70L, 5L);

        when(imports.findById(11L)).thenReturn(Optional.of(imp));
        when(entries.findApprovable(11L)).thenReturn(List.of(entry));
        when(accountBalances.findByAccountIds(anyList())).thenReturn(Map.of(
                2L, new AccountBalanceSnapshot(2L, 1000L, 0L, "VND", 5L, Instant.now())));

        BalanceUpdateApprovalResult result = kafkaService.approve(new ApproveBalanceUpdateCommand(11L, false));

        assertTrue(result.applied());
        assertEquals(1, result.queuedCount());
        assertEquals("Balance updates published to Kafka", result.message());
        assertEquals(BalanceUpdateEntryStatus.QUEUED, entry.getStatus());
        assertEquals(BalanceUpdateImportStatus.APPROVE_SUCCEEDED, imp.getStatus());

        ArgumentCaptor<String> topic = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> key = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate).send(topic.capture(), key.capture(), payload.capture());

        assertEquals("deb_cred.execute.command", topic.getValue());
        assertEquals("101", key.getValue());
        assertTrue(payload.getValue().contains("\"entryId\":101"));
        assertTrue(payload.getValue().contains("\"importId\":11"));
        assertTrue(payload.getValue().contains("\"accountId\":2"));
        assertTrue(payload.getValue().contains("\"direction\":\"CREDIT\""));
        assertTrue(payload.getValue().contains("\"amount\":70"));
    }

    @Test
    void approve_warningWithoutSkip_returnsConflictResultAndKeepsImportRetryable() {
        BalanceUpdateImport imp = validatedImport(12L);
        BalanceUpdateEntry entry = approvableEntry(102L, 12L, 3L, 10L, 1L); // baseline version 1

        when(imports.findById(12L)).thenReturn(Optional.of(imp));
        when(entries.findApprovable(12L)).thenReturn(List.of(entry));
        // live version changed -> WARNING
        when(accountBalances.findByAccountIds(anyList())).thenReturn(Map.of(
                3L, new AccountBalanceSnapshot(3L, 1000L, 0L, "VND", 2L, Instant.now())));

        BalanceUpdateApprovalResult result = pollService.approve(new ApproveBalanceUpdateCommand(12L, false));

        assertFalse(result.applied());
        assertTrue(result.requiresWarningConfirmation());
        assertEquals(1, result.warningCount());
        assertEquals(BalanceUpdateImportStatus.VALIDATE_SUCCEEDED, imp.getStatus());
        assertEquals(BalanceUpdateEntryStatus.WARNING, entry.getStatus());
        verify(kafkaTemplate, never()).send(any(), any(), any());
    }

    private static BalanceUpdateImport validatedImport(Long id) {
        BalanceUpdateImport imp = BalanceUpdateImport.uploading("test.csv");
        imp.setId(id);
        imp.setStatus(BalanceUpdateImportStatus.VALIDATE_SUCCEEDED);
        imp.setTotalCount(1);
        imp.setValidCount(1);
        return imp;
    }

    private static BalanceUpdateEntry approvableEntry(Long entryId, Long importId, Long accountId,
            long amount, Long matchVersion) {
        OffsetDateTime now = OffsetDateTime.now();
        return new BalanceUpdateEntry(entryId, 0L, importId, 1L, accountId, Direction.CREDIT, amount, "VND",
                matchVersion, BalanceUpdateEntryStatus.VALID, null, now, now);
    }
}
