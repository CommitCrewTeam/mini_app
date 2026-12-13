package com.miniecommerce.debcred.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.miniecommerce.common.batch.SpringBatchSupport.BatchFileLifecycle;
import com.miniecommerce.common.batch.BatchJobSubmitter;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.storage.FileUtil;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.*;
import org.springframework.batch.core.launch.JobLauncher;

class BatchFileLifecycleTest {
    @TempDir
    Path directory;

    @Test
    void acceptedJobKeepsFileUntilCompletion() throws Exception {
        var file = Files.createFile(directory.resolve("input.csv"));
        var lifecycle = new BatchFileLifecycle(new FileUtil(directory.toString()));
        var parameters = new JobParametersBuilder().addString("inputFile", file.toString()).toJobParameters();
        var execution = new JobExecution(1L, parameters);
        execution.setStatus(BatchStatus.STARTED);
        execution.setStartTime(LocalDateTime.now());
        var job = mock(Job.class);
        var launcher = mock(JobLauncher.class);
        var saveFailure = mock(Runnable.class);
        when(launcher.run(job, parameters)).thenReturn(execution);

        assertSame(execution, new BatchJobSubmitter(launcher).submitJob(job, parameters,
                lifecycle.createSubmissionFailureHandler(file, saveFailure)));
        assertTrue(Files.exists(file));
        verifyNoInteractions(saveFailure);

        execution.setStatus(BatchStatus.COMPLETED);
        lifecycle.saveJobResultAndDeleteInputFile(execution, () -> assertTrue(Files.exists(file)));
        assertFalse(Files.exists(file));
    }

    @Test
    void rejectedJobDeletesFileEvenWhenSavingFailureThrows() throws Exception {
        var file = Files.createFile(directory.resolve("input.csv"));
        var lifecycle = new BatchFileLifecycle(new FileUtil(directory.toString()));
        var parameters = new JobParameters();
        var execution = new JobExecution(1L, parameters);
        execution.setStatus(BatchStatus.FAILED);
        var job = mock(Job.class);
        var launcher = mock(JobLauncher.class);
        when(launcher.run(job, parameters)).thenReturn(execution);
        var databaseError = new IllegalStateException("Database unavailable");

        var error = assertThrows(AppException.class,
                () -> new BatchJobSubmitter(launcher).submitJob(job, parameters,
                        lifecycle.createSubmissionFailureHandler(file, () -> {
                            throw databaseError;
                        })));

        assertFalse(Files.exists(file));
        assertArrayEquals(new Throwable[]{databaseError}, error.getCause().getSuppressed());
    }

    @Test
    void completedJobDeletesFileEvenWhenSavingResultThrows() throws Exception {
        var file = Files.createFile(directory.resolve("input.csv"));
        var lifecycle = new BatchFileLifecycle(new FileUtil(directory.toString()));
        var execution = new JobExecution(1L, new JobParametersBuilder()
                .addString("inputFile", file.toString()).toJobParameters());
        var databaseError = new IllegalStateException("Database unavailable");

        assertSame(databaseError, assertThrows(IllegalStateException.class,
                () -> lifecycle.saveJobResultAndDeleteInputFile(execution, () -> {
                    throw databaseError;
                })));
        assertFalse(Files.exists(file));
    }

    @Test
    void alreadyStartedFailedJobIsNotASubmissionFailure() throws Exception {
        var execution = new JobExecution(1L, new JobParameters());
        execution.setStatus(BatchStatus.FAILED);
        execution.setStartTime(LocalDateTime.now());
        var job = mock(Job.class);
        var launcher = mock(JobLauncher.class);
        var saveFailure = mock(Runnable.class);
        when(launcher.run(job, execution.getJobParameters())).thenReturn(execution);

        assertSame(execution, new BatchJobSubmitter(launcher)
                .submitJob(job, execution.getJobParameters(), saveFailure));
        verifyNoInteractions(saveFailure);
    }
}
