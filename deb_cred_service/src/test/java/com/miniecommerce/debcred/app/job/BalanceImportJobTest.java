package com.miniecommerce.debcred.app.job;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.common.transaction.SpringTransactionRunner;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateEntryRepositoryPort;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.*;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;

class BalanceImportJobTest {
    @TempDir
    Path directory;

    @Test
    void rejectedValidationSubmissionMarksFailureWithoutLoadingHeader() throws Exception {
        var imports = mock(BalanceUpdateImportRepositoryPort.class);
        var entries = mock(BalanceUpdateEntryRepositoryPort.class);
        var launcher = mock(org.springframework.batch.core.launch.JobLauncher.class);
        when(imports.claimForValidation(1L)).thenReturn(true);
        when(launcher.run(any(Job.class), any(JobParameters.class)))
                .thenThrow(new org.springframework.core.task.TaskRejectedException("Busy"));
        var job = new BalanceValidationJob(new BatchJobSubmitter(launcher), mock(Job.class), imports, entries,
                new SpringTransactionRunner(new ResourcelessTransactionManager()));

        assertThrows(com.miniecommerce.common.exception.AppException.class,
                () -> job.submitValidation(1L));

        verify(imports).claimForValidation(1L);
        verify(launcher).run(any(Job.class), any(JobParameters.class));
        verify(imports).markValidationFailedIfInProgress(1L, "Cannot start validation job");
        verifyNoMoreInteractions(imports);
    }

    @Test
    void completedBackgroundJobSavesSummaryAndDeletesFile() throws Exception {
        var imports = mock(BalanceUpdateImportRepositoryPort.class);
        var entries = mock(BalanceUpdateEntryRepositoryPort.class);
        var header = BalanceUpdateImport.uploading("input.csv");
        header.setId(1L);
        when(imports.findById(1L)).thenReturn(Optional.of(header));
        when(entries.summarizeStatuses(1L)).thenReturn(
                new com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary(2, 1, 1, 0, 0, 0));
        var file = Files.createFile(directory.resolve("input.csv"));
        var job = job(imports, entries);
        var execution = new JobExecution(1L, new JobParametersBuilder()
                .addLong("importId", 1L).addString("inputFile", file.toString()).toJobParameters());
        execution.setStatus(BatchStatus.COMPLETED);
        job.finishImportPipeline(execution);
        assertEquals(BalanceUpdateImportStatus.VALIDATE_SUCCEEDED, header.getStatus());
        verify(entries).summarizeStatuses(1L);
        verify(imports).save(header);
        assertFalse(Files.exists(file));
    }

    @Test
    void failedBackgroundJobRecordsErrorAndDeletesFileWithoutThrowing() throws Exception {
        var imports = mock(BalanceUpdateImportRepositoryPort.class);
        var entries = mock(BalanceUpdateEntryRepositoryPort.class);
        var header = BalanceUpdateImport.uploading("input.csv");
        header.setId(1L);
        when(imports.findById(1L)).thenReturn(Optional.of(header));
        when(entries.summarizeStatuses(1L)).thenReturn(
                new com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary(0, 0, 0, 0, 0, 0));
        var file = Files.createFile(directory.resolve("input.csv"));
        var job = job(imports, entries);
        var execution = new JobExecution(1L, new JobParametersBuilder()
                .addLong("importId", 1L).addString("inputFile", file.toString()).toJobParameters());
        execution.setStatus(BatchStatus.FAILED);
        execution.addFailureException(new IllegalStateException("Account service unavailable"));
        assertDoesNotThrow(() -> job.finishImportPipeline(execution));
        assertEquals(BalanceUpdateImportStatus.UPLOAD_FAILED, header.getStatus());
        assertEquals("Account service unavailable", header.getError());
        verify(imports).save(header);
        assertFalse(Files.exists(file));
    }

    private BalanceImportJob job(BalanceUpdateImportRepositoryPort imports,
                                 BalanceUpdateEntryRepositoryPort entries) {
        return new BalanceImportJob(mock(BatchJobSubmitter.class), mock(Job.class),
                imports, entries, new SpringTransactionRunner(new ResourcelessTransactionManager()),
                new FileUtil(directory.toString()));
    }
}
