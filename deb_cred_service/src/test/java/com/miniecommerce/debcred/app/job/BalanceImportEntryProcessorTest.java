package com.miniecommerce.debcred.app.job;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.transaction.SpringTransactionRunner;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateSourceRow;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;

/** Every non-blank CSV row must reach the writer; a blank line stops the run. */
class BalanceImportEntryProcessorTest {

    private final BalanceImportJob job = new BalanceImportJob(
            mock(BatchJobSubmitter.class), mock(Job.class), mock(Job.class),
            mock(com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort.class),
            mock(com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort.class),
            new SpringTransactionRunner(new ResourcelessTransactionManager()),
            mock(com.miniecommerce.common.storage.FileUtil.class));

    @Test
    void missingAccountIdIsPersistedAsInvalidInsteadOfBeingDropped() throws Exception {
        var entry = job.balanceImportEntryProcessor().process(
                new BalanceUpdateSourceRow(3, "", "DEBIT", "100", "USD", null, false));
        assertNotNull(entry);
        assertEquals(BalanceUpdateEntryStatus.INVALID, entry.getStatus());
        assertEquals("account_id is required", entry.getErrorMessage());
    }

    @Test
    void unparseableColumnsArePersistedAsInvalid() throws Exception {
        var entry = job.balanceImportEntryProcessor().process(
                new BalanceUpdateSourceRow(4, null, null, null, null, "Cannot parse CSV columns", false));
        assertNotNull(entry);
        assertEquals(BalanceUpdateEntryStatus.INVALID, entry.getStatus());
        assertEquals("Cannot parse CSV columns", entry.getErrorMessage());
    }

    @Test
    void nonNumericAccountIdIsPersistedAsInvalid() throws Exception {
        var entry = job.balanceImportEntryProcessor().process(
                new BalanceUpdateSourceRow(5, "abc", "DEBIT", "100", "USD", null, false));
        assertNotNull(entry);
        assertEquals(BalanceUpdateEntryStatus.INVALID, entry.getStatus());
        assertEquals("account_id must be a valid number", entry.getErrorMessage());
    }

    @Test
    void invalidDirectionIsPersistedAsInvalid() throws Exception {
        var entry = job.balanceImportEntryProcessor().process(
                new BalanceUpdateSourceRow(6, "42", "SIDEWAYS", "100", "USD", null, false));
        assertNotNull(entry);
        assertEquals(BalanceUpdateEntryStatus.INVALID, entry.getStatus());
        assertEquals("direction must be DEBIT or CREDIT", entry.getErrorMessage());
    }

    @Test
    void validRowIsAccepted() throws Exception {
        var entry = job.balanceImportEntryProcessor().process(
                new BalanceUpdateSourceRow(7, "42", "CREDIT", "100", "USD", null, false));
        assertNotNull(entry);
        assertEquals(BalanceUpdateEntryStatus.VALID, entry.getStatus());
        assertEquals(42L, entry.getAccountId());
    }
}
