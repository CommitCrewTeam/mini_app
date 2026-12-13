package com.miniecommerce.debcredworker.app.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.miniecommerce.common.transaction.SpringTransactionRunner;
import com.miniecommerce.debcredworker.app.port.outbound.AccountAdjustmentPort;
import com.miniecommerce.debcredworker.app.port.outbound.AdjustmentAttemptRepositoryPort;
import com.miniecommerce.debcredworker.app.port.outbound.BalanceUpdateEntryPort;
import com.miniecommerce.debcredworker.domain.AdjustmentAttempt;
import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentOutcome;
import com.miniecommerce.debcredworker.domain.enums.AdjustmentStatus;
import com.miniecommerce.debcredworker.domain.enums.Direction;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;

import java.time.OffsetDateTime;
import java.util.Optional;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

/**
 * Integration-style test across real worker service + domain objects with mocked ports.
 * Covers both delivery modes' shared processing logic (poll job and kafka listener both call apply()).
 */
@ExtendWith(MockitoExtension.class)
class BalanceUpdateWorkerServiceIntegrationTest {

    @Mock
    AdjustmentAttemptRepositoryPort attempts;
    @Mock
    BalanceUpdateEntryPort entries;
    @Mock
    AccountAdjustmentPort accountAdjustments;

    BalanceUpdateWorkerService service;
    EmbeddedDatabase database;

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder().generateUniqueName(true)
                .setType(EmbeddedDatabaseType.H2).build();
        service = new BalanceUpdateWorkerService(attempts, entries, accountAdjustments,
                new SpringTransactionRunner(new DataSourceTransactionManager(database)));
    }

    @AfterEach
    void tearDown() {
        database.shutdown();
    }

    @Test
    void apply_success_marksAttemptAppliedAndEntryApplied() {
        BalanceUpdateCommand cmd = cmd();
        when(attempts.claim(cmd)).thenReturn(true);
        when(accountAdjustments.adjust(cmd, "debcred:entry:100")).thenReturn(new AdjustmentOutcome(true, null, 900L));

        service.apply(cmd);

        verify(attempts).markApplied(100L, 900L);
        verify(entries).markOutcome(100L, "APPLIED", null);
        verify(attempts, never()).markRejected(any(), any());
        verify(attempts, never()).markFailed(any(), any());
    }

    @Test
    void apply_rejected_marksAttemptRejectedAndEntryRejected() {
        BalanceUpdateCommand cmd = cmd();
        when(attempts.claim(cmd)).thenReturn(true);
        when(accountAdjustments.adjust(cmd, "debcred:entry:100"))
                .thenReturn(new AdjustmentOutcome(false, "INSUFFICIENT_FUNDS", 50L));

        service.apply(cmd);

        verify(attempts).markRejected(100L, "INSUFFICIENT_FUNDS");
        verify(entries).markOutcome(100L, "REJECTED", "INSUFFICIENT_FUNDS");
        verify(attempts, never()).markApplied(any(), any());
    }

    @Test
    void apply_transientFailure_marksFailedAndRethrowsForRetry() {
        BalanceUpdateCommand cmd = cmd();
        when(attempts.claim(cmd)).thenReturn(true);
        when(accountAdjustments.adjust(cmd, "debcred:entry:100"))
                .thenThrow(new RuntimeException("account service timeout"));

        RuntimeException ex = assertThrows(RuntimeException.class, () -> service.apply(cmd));

        assertEquals("account service timeout", ex.getMessage());
        verify(attempts).markFailed(100L, "account service timeout");
        verify(entries, never()).markOutcome(any(), any(), any());
    }

    @Test
    void apply_duplicateTerminalAttempt_skips() {
        BalanceUpdateCommand cmd = cmd();
        when(attempts.claim(cmd)).thenReturn(false);
        when(attempts.findById(100L)).thenReturn(Optional.of(terminalAttempt()));

        service.apply(cmd);

        verify(accountAdjustments, never()).adjust(any(), any());
        verify(entries, never()).markOutcome(any(), any(), any());
    }

    @Test
    void apply_invalidCommand_isDropped() {
        service.apply(new BalanceUpdateCommand("m", 1L, 2L, 3L, "CREDIT", 10, "VND", 99)); // bad schema

        verify(attempts, never()).claim(any());
        verify(accountAdjustments, never()).adjust(any(), any());
    }

    private static BalanceUpdateCommand cmd() {
        return new BalanceUpdateCommand("10:100", 10L, 100L, 2L, "CREDIT", 100L, "VND", 1);
    }

    private static AdjustmentAttempt terminalAttempt() {
        OffsetDateTime now = OffsetDateTime.now();
        return new AdjustmentAttempt(100L, 1L, "10:100", 10L, 2L, Direction.CREDIT, 100L, "VND",
                AdjustmentStatus.APPLIED, null, 900L, now, now);
    }
}
