package com.miniecommerce.debcred.app.job;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.transaction.SpringTransactionRunner;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.port.outbound.AccountBalanceQueryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.AccountBalanceSnapshot;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalOutcome;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;
import com.miniecommerce.debcred.domain.enums.Direction;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.core.JdbcTemplate;
import com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateImportJdbcRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApprovalPipelineTest {
    private final AccountBalanceQueryPort accounts = mock(AccountBalanceQueryPort.class);
    private final BalanceUpdateEntryRepositoryPort entries = mock(BalanceUpdateEntryRepositoryPort.class);
    private final BalanceUpdateImportRepositoryPort imports = mock(BalanceUpdateImportRepositoryPort.class);
    private ApprovalJobSupport support;
    private EmbeddedDatabase database;
    private JdbcTemplate jdbc;
    private final List<BalanceUpdateEntry> rows = new ArrayList<>();
    private final BalanceUpdateImport header = BalanceUpdateImport.uploading("input.csv");

    @BeforeEach
    void setUp() {
        database = new EmbeddedDatabaseBuilder().generateUniqueName(true).setType(EmbeddedDatabaseType.H2).build();
        jdbc = new JdbcTemplate(database);
        jdbc.execute("CREATE TABLE balance_update_import (id BIGINT PRIMARY KEY, version BIGINT, status VARCHAR(30), error VARCHAR(2000), updated_at TIMESTAMP)");
        jdbc.execute("INSERT INTO balance_update_import (id, version, status) VALUES (1, 1, 'APPROVE_IN_PROGRESS')");
        jdbc.execute("CREATE TABLE balance_update_entry (id BIGINT PRIMARY KEY, import_id BIGINT, version BIGINT, status VARCHAR(30))");
        support = new ApprovalJobSupport(accounts, imports, entries,
                new SpringTransactionRunner(new DataSourceTransactionManager(database)));
        header.setId(1L);
        header.setVersion(0L);
        header.setStatus(BalanceUpdateImportStatus.VALIDATE_SUCCEEDED);
        rows.add(entry(10L));
        when(imports.findById(1L)).thenReturn(java.util.Optional.of(header));
        when(imports.claimImportForApproval(header)).thenReturn(true);
        doAnswer(call -> {
            new BalanceUpdateImportJdbcRepository(jdbc).recordApprovalError(call.getArgument(0), call.getArgument(1));
            header.setError(jdbc.queryForObject("SELECT error FROM balance_update_import WHERE id = 1", String.class));
            header.setVersion(jdbc.queryForObject("SELECT version FROM balance_update_import WHERE id = 1", Long.class));
            return null;
        }).when(imports).recordApprovalError(anyLong(), anyString());
        when(imports.finishApproval(1L)).thenAnswer(call -> java.util.Optional.of(finishApprovalInDatabase()));
        when(entries.countApprovableEntries(1L)).thenAnswer(call -> count(BalanceUpdateEntryStatus.VALID)
                + count(BalanceUpdateEntryStatus.WARNING));
        when(entries.findPage(eq(1L), anyInt(), anyInt())).thenAnswer(call -> {
            insertMissingRows();
            int page = call.getArgument(1);
            int size = call.getArgument(2);
            return rows.stream().skip((long) page * size).limit(size).toList();
        });
        when(entries.markPageQueued(eq(1L), anyLong(), anyLong())).thenAnswer(call ->
                markPageQueuedInDatabase(call.getArgument(1), call.getArgument(2)));
        when(entries.findApprovableEntries(eq(1L), anyInt())).thenAnswer(call -> rows.stream()
                .filter(row -> BalanceUpdateEntry.approvableStatuses().contains(row.getStatus()))
                .limit((int) call.getArgument(1)).toList());
        when(entries.summarizeStatuses(1L)).thenAnswer(call -> new BalanceUpdateApprovalSummary(rows.size(),
                count(BalanceUpdateEntryStatus.VALID), count(BalanceUpdateEntryStatus.WARNING),
                count(BalanceUpdateEntryStatus.INVALID), count(BalanceUpdateEntryStatus.QUEUED),
                count(BalanceUpdateEntryStatus.PENDING_VALIDATION)));
        when(entries.saveApprovalEntryChanges(anyList())).thenAnswer(call -> saveRows(call.getArgument(0)));
        when(accounts.findByAccountIds(anyCollection())).thenAnswer(call -> {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            return snapshots(5L);
        });
    }

    private com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult runApproval(
            ApproveBalanceUpdateCommand command, int batchSize,
            java.util.function.Consumer<BalanceUpdateEntry> enqueue, String message) {
        return support.runApproval(command, batchSize, batch -> batch.forEach(enqueue), message);
    }

    @Test
    void outboxInsertAndQueueTransitionRollbackTogether() {
        rows.add(entry(11L));
        jdbc.execute("CREATE TABLE balance_update_outbox (entry_id BIGINT PRIMARY KEY, topic VARCHAR(255), payload VARCHAR(4000))");
        var outbox = new com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateOutboxJdbcRepository(
                jdbc, new com.fasterxml.jackson.databind.ObjectMapper(), "commands");
        var result = support.runApproval(new ApproveBalanceUpdateCommand(1L, true), 100, batch -> {
            outbox.enqueue(batch);
            assertEquals(2L, jdbc.queryForObject("SELECT COUNT(*) FROM balance_update_outbox", Long.class));
            throw new IllegalStateException("Failure after inserting outbox");
        }, "Queued");
        assertFalse(result.applied());
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM balance_update_outbox", Long.class));
        assertEquals(0L, countRows("QUEUED"));
        assertEquals(2L, countRows("VALID"));
    }

    @Test
    void outboxApprovalPersistsOneHundredRowsPerBatchWithoutSending() {
        for (long id = 11; id <= 210; id++) rows.add(entry(id));
        jdbc.execute("CREATE TABLE balance_update_outbox (entry_id BIGINT PRIMARY KEY, topic VARCHAR(255), payload VARCHAR(4000))");
        var outbox = new com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateOutboxJdbcRepository(
                jdbc, new com.fasterxml.jackson.databind.ObjectMapper(), "commands");
        var sizes = new ArrayList<Integer>();
        var job = new ApproveOutboxJob(support, batch -> {
            sizes.add(batch.size());
            outbox.enqueue(batch);
        }, 100);
        var result = job.approve(new ApproveBalanceUpdateCommand(1L, true));
        assertTrue(result.applied());
        assertEquals(List.of(100, 100, 1), sizes);
        assertEquals(201L, countRows("QUEUED"));
        assertEquals(201L, jdbc.queryForObject("SELECT COUNT(*) FROM balance_update_outbox", Long.class));
    }

    @Test
    void readsBoundedPagesChecksAccountsAndEnqueuesInsideTransaction() {
        rows.add(entry(11L));
        rows.add(entry(12L));
        var published = new ArrayList<Long>();
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, false), 1, row -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(BalanceUpdateEntryStatus.QUEUED, row.getStatus());
            published.add(row.getId());
            // Worker may finish before approve returns.
            row.setStatus(BalanceUpdateEntryStatus.APPLIED);
            jdbc.update("UPDATE balance_update_entry SET status = ? WHERE id = ?", row.getStatus().name(), row.getId());
        }, "Published");

        assertTrue(result.applied());
        assertEquals(3, result.queuedCount());
        assertEquals(List.of(10L, 11L, 12L), published);
        verify(accounts, times(3)).findByAccountIds(anyCollection());
        verify(entries, times(3)).saveApprovalEntryChanges(argThat(batch -> batch.size() == 1));
        // One statement per page moves the rows to QUEUED; no entity is loaded and saved back.
        verify(entries, times(3)).markPageQueued(eq(1L), anyLong(), anyLong());
        verify(imports).finishApproval(1L);
        verify(imports, never()).save(any());
        assertEquals(BalanceUpdateImportStatus.APPROVE_SUCCEEDED, header.getStatus());
    }

    @Test
    void writesFinalStatusOncePerApprovalInOneStatement() {
        for (long id = 11; id <= 13; id++) rows.add(entry(id));
        runApproval(new ApproveBalanceUpdateCommand(1L, true), 1, row -> {}, "Published");

        // Counting entries and deciding the status happen in the finishApproval statement itself.
        verify(imports, times(1)).finishApproval(1L);
        verify(imports, never()).save(any());
    }

    @Test
    void writesFinalStatusWithOneUpdateInsteadOfSavingTheHeader() {
        when(accounts.findByAccountIds(anyCollection())).thenReturn(Map.of());
        runApproval(new ApproveBalanceUpdateCommand(1L, true), 1, row -> {}, "Published");

        verify(imports).finishApproval(1L);
        verify(imports, never()).save(any());
        assertEquals(BalanceUpdateImportStatus.APPROVE_VALIDATION_FAILED, header.getStatus());
    }

    @Test
    void marksThePageQueuedInOneStatement() {
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 10, row -> {}, "Published");

        verify(entries, times(1)).markPageQueued(1L, 10L, 10L);
        // Only the validation step saves entities; the queue step writes rows directly in SQL.
        verify(entries, times(1)).saveApprovalEntryChanges(anyList());
        assertTrue(result.applied());
    }

    @Test
    void marksOnlyTheValidatedPageBounds() {
        rows.add(entry(11L));
        rows.add(entry(12L));
        runApproval(new ApproveBalanceUpdateCommand(1L, true), 2, row -> {}, "Published");

        verify(entries).markPageQueued(1L, 10L, 11L);
        verify(entries).markPageQueued(1L, 12L, 12L);
        // validation write and queue write both bumped the version, so the queue used fresh rows.
        assertEquals(2L, rows.get(0).getVersion());
        assertEquals(2L, rows.get(1).getVersion());
        assertEquals(2L, rows.get(2).getVersion());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void balanceDriftRequiresConfirmation(boolean confirmed) {
        when(accounts.findByAccountIds(anyCollection())).thenReturn(snapshots(6L));
        var published = new ArrayList<Long>();
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, confirmed), 1,
                row -> published.add(row.getId()), "Published");
        assertEquals(confirmed ? 0 : 1, result.warningCount());
        assertEquals(confirmed, result.applied());
        assertEquals(!confirmed, result.requiresWarningConfirmation());
        assertEquals(confirmed ? List.of(10L) : List.of(), published);
    }

    @Test
    void accountOutageCannotBeBypassedByWarningConfirmation() {
        when(accounts.findByAccountIds(anyCollection())).thenThrow(new IllegalStateException("offline"));
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 1,
                row -> fail("Must not publish"), "Published");
        assertFalse(result.applied());
        assertFalse(result.requiresWarningConfirmation());
        assertEquals(BalanceUpdateImportStatus.VALIDATE_SUCCEEDED, header.getStatus());
        verify(entries, never()).findApprovableEntries(anyLong(), anyInt());
    }

    @ParameterizedTest
    @ValueSource(strings = {"INVALID_ALREADY", "INVALID_ACCOUNT", "WARNING", "OUTAGE", "CONFLICT"})
    void skipsEntireBadMiddleBatchAndPublishesBothGoodBatches(String failure) {
        for (long id = 11; id <= 15; id++) rows.add(entry(id));
        if (failure.equals("INVALID_ALREADY")) {
            header.setStatus(BalanceUpdateImportStatus.VALIDATE_FAILED);
            rows.get(3).setStatus(BalanceUpdateEntryStatus.INVALID);
        }
        if (failure.equals("INVALID_ACCOUNT")) rows.get(3).setAccountId(999L);
        if (failure.equals("WARNING")) rows.get(3).setMatchVersion(4L);
        if (failure.equals("OUTAGE")) {
            when(accounts.findByAccountIds(anyCollection())).thenReturn(snapshots(5L))
                    .thenThrow(new IllegalStateException("offline")).thenReturn(snapshots(5L));
        }
        if (failure.equals("CONFLICT")) {
            doAnswer(call -> {
                List<BalanceUpdateEntry> batch = call.getArgument(0);
                return saveRows(batch.getFirst().getId() == 12L ? List.of(batch.getFirst()) : batch);
            }).when(entries).saveApprovalEntryChanges(anyList());
        }
        var published = new ArrayList<Long>();
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, false), 2,
                row -> published.add(row.getId()), "Published");

        assertEquals(List.of(10L, 11L, 14L, 15L), published);
        assertEquals(4, result.queuedCount());
        assertFalse(result.applied());
        assertEquals(BalanceUpdateImportStatus.APPROVE_FAILED, header.getStatus());
        // Fixed pages of ALL rows: never regroup only eligible rows after a rejection.
        verify(entries).findPage(1L, 0, 2);
        verify(entries).findPage(1L, 1, 2);
        verify(entries).findPage(1L, 2, 2);
        verify(entries, never()).findApprovableEntries(anyLong(), anyInt());
    }

    @Test
    void missingAccountPreventsPublication() {
        when(accounts.findByAccountIds(anyCollection())).thenReturn(Map.of());
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 1,
                row -> fail("Must not publish"), "Published");
        assertFalse(result.applied());
        assertEquals(BalanceUpdateImportStatus.APPROVE_VALIDATION_FAILED, header.getStatus());
    }

    @Test
    void validationVersionConflictPreventsPublication() {
        doReturn(List.of()).when(entries).saveApprovalEntryChanges(anyList());
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 1,
                row -> fail("Must not publish"), "Published");
        assertFalse(result.applied());
        verify(entries, never()).findApprovableEntries(anyLong(), anyInt());
    }

    @Test
    void pageChangedAfterValidationSkipsWholePage() {
        doReturn(List.of()).when(entries).markPageQueued(1L, 10L, 10L);
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 1,
                row -> fail("Must not publish"), "Published");
        assertFalse(result.applied());
        assertEquals(BalanceUpdateImportStatus.VALIDATE_SUCCEEDED, header.getStatus());
        assertTrue(jdbc.queryForObject("SELECT error FROM balance_update_import WHERE id = 1", String.class)
                .contains("Page changed"));
        verify(entries, never()).findApprovableEntries(anyLong(), anyInt());
    }

    @Test
    void enqueueFailureRollsBackQueueTransitionButLaterBatchesContinue() {
        rows.add(entry(11L));
        var published = new ArrayList<Long>();
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 1, row -> {
            if (row.getId() == 10L) throw new IllegalStateException("Outbox unavailable");
            published.add(row.getId());
        }, "Published");
        assertFalse(result.applied());
        assertEquals(1, result.queuedCount());
        assertEquals("VALID", jdbc.queryForObject("SELECT status FROM balance_update_entry WHERE id = 10", String.class));
        assertEquals(List.of(11L), published);
        assertEquals(BalanceUpdateImportStatus.APPROVE_FAILED, header.getStatus());
    }

    @Test
    void concurrentApprovalCannotReadOrPublishEntries() {
        when(imports.claimImportForApproval(header)).thenReturn(false);
        assertThrows(AppException.class, () -> runApproval(new ApproveBalanceUpdateCommand(1L, true), 1,
                row -> fail("Must not publish"), "Published"));
        verifyNoInteractions(entries, accounts);
    }

    @Test
    void oneVersionConflictRollsBackWholeBatchInDatabase() {
        for (long id = 11; id <= 15; id++) rows.add(entry(id));
        insertMissingRows();
        jdbc.update("UPDATE balance_update_entry SET version = 1 WHERE id = 13");
        var published = new ArrayList<Long>();
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 2, row -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals("QUEUED", jdbc.queryForObject("SELECT status FROM balance_update_entry WHERE id = ?", String.class, row.getId()));
            published.add(row.getId());
        }, "Published");
        assertEquals(List.of(10L, 11L, 14L, 15L), published);
        assertEquals(4, result.queuedCount());
        assertEquals("VALID", jdbc.queryForObject("SELECT status FROM balance_update_entry WHERE id = 12", String.class));
        assertEquals(0L, jdbc.queryForObject("SELECT version FROM balance_update_entry WHERE id = 12", Long.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"APPLIED", "REJECTED"})
    void databaseSummaryCountsWorkerProcessedEntries(String status) {
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 1, row -> {
            jdbc.update("UPDATE balance_update_entry SET status = ? WHERE id = ?", status, row.getId());
        }, "Published");
        assertTrue(result.applied());
        assertEquals(1, result.queuedCount());
        assertEquals(status, jdbc.queryForObject(
                "SELECT status FROM balance_update_entry WHERE id = 10", String.class));
    }

    @Test
    void readErrorIsPersistedAndPreventsFalseSuccess() {
        doAnswer(call -> {
            insertMissingRows();
            return List.of(rows.getFirst());
        }).when(entries).findPage(1L, 0, 1);
        doThrow(new IllegalStateException("read failed")).when(entries).findPage(1L, 1, 1);
        var result = runApproval(new ApproveBalanceUpdateCommand(1L, true), 1, row -> {}, "Published");
        assertFalse(result.applied());
        assertEquals(1, result.queuedCount());
        assertTrue(jdbc.queryForObject("SELECT error FROM balance_update_import WHERE id = 1", String.class).contains("read failed"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"VALIDATE_SUCCEEDED", "VALIDATE_FAILED"})
    void databaseClaimAllowsBothCompletedValidationStates(String status) {
        var database = new org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder()
                .generateUniqueName(true)
                .setType(org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType.H2).build();
        try {
            var jdbc = new org.springframework.jdbc.core.JdbcTemplate(database);
            jdbc.execute("CREATE TABLE balance_update_import (id BIGINT PRIMARY KEY, version BIGINT, status VARCHAR(30), error VARCHAR(2000), updated_at TIMESTAMP)");
            jdbc.update("INSERT INTO balance_update_import (id, version, status) VALUES (1, 0, ?)", status);
            var repository = new com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateImportJdbcRepository(jdbc);
            assertEquals(1, repository.claimImportForApproval(1L, 0L));
            assertEquals(0, repository.claimImportForApproval(1L, 0L));
        } finally {
            database.shutdown();
        }
    }

    /**
     * Mirrors the production finishApproval statement (counts + CASE) so the mocked port still
     * behaves like the database it replaces. The SQL itself is only exercised on PostgreSQL.
     */
    private BalanceUpdateApprovalOutcome finishApprovalInDatabase() {
        long total = countRows();
        long invalid = countRows("INVALID");
        long warnings = countRows("WARNING");
        long pending = countRows("PENDING_VALIDATION");
        long processed = countRows("QUEUED", "APPLIED", "REJECTED");
        String previousError = header.getError();

        BalanceUpdateImportStatus status;
        String error;
        if (total > 0 && processed == total && previousError == null) {
            status = BalanceUpdateImportStatus.APPROVE_SUCCEEDED;
            error = null;
        } else {
            error = processed + " entries queued or processed; " + invalid + " invalid; "
                    + warnings + " warnings; " + pending + " pending"
                    + (previousError == null ? "" : "; " + previousError);
            if (processed == 0 && invalid == 0 && pending == 0 && total > 0) {
                status = BalanceUpdateImportStatus.VALIDATE_SUCCEEDED;
            } else if (processed == 0 && previousError == null) {
                status = BalanceUpdateImportStatus.APPROVE_VALIDATION_FAILED;
            } else {
                status = BalanceUpdateImportStatus.APPROVE_FAILED;
            }
        }
        jdbc.update("UPDATE balance_update_import SET status = ?, error = ?, version = version + 1 WHERE id = 1",
                status.name(), error);
        return new BalanceUpdateApprovalOutcome(status, error, invalid, warnings, pending, processed);
    }

    private long countRows(String... statuses) {
        String filter = statuses.length == 0 ? ""
                : " AND status IN (" + String.join(",", java.util.Collections.nCopies(statuses.length, "?")) + ")";
        return jdbc.queryForObject("SELECT COUNT(*) FROM balance_update_entry WHERE import_id = 1" + filter,
                Long.class, (Object[]) statuses);
    }

    /**
     * Mirrors the production queue statement (UPDATE ... RETURNING) so the mocked port still
     * behaves like the database: only rows still approvable inside the page bounds come back,
     * already QUEUED and with the version bumped. The SQL itself only runs on PostgreSQL.
     */
    private List<BalanceUpdateEntry> markPageQueuedInDatabase(long first, long last) {
        insertMissingRows();
        assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
        var queued = rows.stream()
                .filter(row -> row.getId() >= first && row.getId() <= last)
                .filter(row -> BalanceUpdateEntry.approvableStatuses().contains(row.getStatus()))
                .toList();
        for (var row : queued) {
            row.setStatus(BalanceUpdateEntryStatus.QUEUED);
            row.setVersion(row.getVersion() + 1);
            jdbc.update("UPDATE balance_update_entry SET status = ?, version = version + 1 WHERE id = ?",
                    row.getStatus().name(), row.getId());
        }
        return queued;
    }

    private List<BalanceUpdateEntry> saveRows(List<BalanceUpdateEntry> batch) {
        assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
        var saved = new ArrayList<BalanceUpdateEntry>();
        for (var row : batch) {
            if (jdbc.update("UPDATE balance_update_entry SET status = ?, version = version + 1 WHERE id = ? AND version = ?",
                    row.getStatus().name(), row.getId(), row.getVersion()) == 1) {
                row.setVersion(row.getVersion() + 1);
                saved.add(row);
            }
        }
        return saved;
    }

    @AfterEach
    void closeDatabase() {
        database.shutdown();
    }

    private void insertMissingRows() {
        for (var row : rows) {
            if (jdbc.queryForObject("SELECT COUNT(*) FROM balance_update_entry WHERE id = ?", Long.class, row.getId()) == 0) {
                jdbc.update("INSERT INTO balance_update_entry VALUES (?, ?, ?, ?)",
                        row.getId(), row.getImportId(), row.getVersion(), row.getStatus().name());
            }
        }
    }

    private long count(BalanceUpdateEntryStatus status) {
        return rows.stream().filter(row -> row.getStatus() == status).count();
    }

    private Map<Long, AccountBalanceSnapshot> snapshots(long version) {
        return Map.of(100L, new AccountBalanceSnapshot(100L, 1000, 0, "VND", version, null));
    }

    private BalanceUpdateEntry entry(Long id) {
        return new BalanceUpdateEntry(id, 0L, 1L, id, 100L, Direction.CREDIT, 100L, "VND", "key-" + id,
                5L, BalanceUpdateEntryStatus.VALID, null, null, null);
    }
}
