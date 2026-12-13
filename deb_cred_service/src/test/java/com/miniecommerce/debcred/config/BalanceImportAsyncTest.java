package com.miniecommerce.debcred.config;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.repository.JobRepository;

class BalanceImportAsyncTest {
    @Test
    void submissionReturnsWhileJobIsStillRunning() throws Exception {
        var config = new BatchConfiguration();
        var executor = config.balanceImportExecutor(1, 1);
        executor.initialize();
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var finished = new CountDownLatch(1);
        try {
            var repository = mock(JobRepository.class);
            var job = mock(Job.class);
            var parameters = new JobParameters();
            var execution = new JobExecution(1L, parameters);
            when(job.getName()).thenReturn("test-import");
            when(job.getJobParametersValidator()).thenReturn(value -> {
            });
            when(repository.createJobExecution("test-import", parameters)).thenReturn(execution);
            doAnswer(call -> {
                started.countDown();
                assertTrue(release.await(5, TimeUnit.SECONDS));
                finished.countDown();
                return null;
            }).when(job).execute(execution);
            var submitter = config.balanceImportSubmitter(repository, executor);
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(2),
                    () -> assertSame(execution, submitter.submitJob(job, parameters,
                            () -> fail("Submission should succeed"))));
            assertTrue(started.await(2, TimeUnit.SECONDS));
            assertEquals(1, finished.getCount());
            release.countDown();
            assertTrue(finished.await(2, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            executor.shutdown();
        }
    }
}
