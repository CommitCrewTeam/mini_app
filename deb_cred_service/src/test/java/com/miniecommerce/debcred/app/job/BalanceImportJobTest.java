package com.miniecommerce.debcred.app.job;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.storage.FileUtil;
import com.miniecommerce.common.transaction.SpringTransactionRunner;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateImportRepositoryPort;

import java.nio.file.Files;
import java.nio.file.Path;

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
        var launcher = mock(org.springframework.batch.core.launch.JobLauncher.class);
        when(imports.claimForValidation(1L)).thenReturn(true);
        when(launcher.run(any(Job.class), any(JobParameters.class)))
                .thenThrow(new org.springframework.core.task.TaskRejectedException("Busy"));
        var job = new BalanceValidationJob(new BatchJobSubmitter(launcher), mock(Job.class), imports,
                new SpringTransactionRunner(new ResourcelessTransactionManager()));

        assertThrows(com.miniecommerce.common.exception.AppException.class,
                () -> job.submitValidation(1L));

        verify(imports).claimForValidation(1L);
        verify(launcher).run(any(Job.class), any(JobParameters.class));
        verify(imports).markValidationFailedIfInProgress(1L, "Cannot start validation job");
        verifyNoMoreInteractions(imports);
    }

    @Test
    void completedBackgroundJobFinishesImportAndDeletesFile() throws Exception {
        var imports = mock(BalanceUpdateImportRepositoryPort.class);
        var file = Files.createFile(directory.resolve("input.csv"));
        var job = job(imports);
        var execution = new JobExecution(1L, new JobParametersBuilder()
                .addLong("importId", 1L).addString("inputFile", file.toString()).toJobParameters());
        execution.setStatus(BatchStatus.COMPLETED);
        job.finishImportPipeline(execution);
        verify(imports).finishValidation(1L);
        verifyNoMoreInteractions(imports);
        assertFalse(Files.exists(file));
    }

    @Test
    void failedBackgroundJobStillFinishesImportWithoutThrowing() throws Exception {
        var imports = mock(BalanceUpdateImportRepositoryPort.class);
        var file = Files.createFile(directory.resolve("input.csv"));
        var job = job(imports);
        var execution = new JobExecution(1L, new JobParametersBuilder()
                .addLong("importId", 1L).addString("inputFile", file.toString()).toJobParameters());
        execution.setStatus(BatchStatus.FAILED);
        execution.addFailureException(new IllegalStateException("Account service unavailable"));
        assertDoesNotThrow(() -> job.finishImportPipeline(execution));
        verify(imports).finishValidation(1L);
        assertFalse(Files.exists(file));
    }

    private BalanceImportJob job(BalanceUpdateImportRepositoryPort imports) {
        return new BalanceImportJob(mock(BatchJobSubmitter.class), mock(Job.class),
                imports, new SpringTransactionRunner(new ResourcelessTransactionManager()),
                new FileUtil(directory.toString()));
    }
}
