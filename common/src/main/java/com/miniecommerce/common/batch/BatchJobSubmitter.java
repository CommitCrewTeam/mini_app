package com.miniecommerce.common.batch;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.core.task.TaskRejectedException;

public final class BatchJobSubmitter {
    private final JobLauncher launcher;

    public BatchJobSubmitter(JobLauncher launcher) {
        this.launcher = launcher;
    }

    /**
     * Submits a job and handles submission failure.
     */
    public JobExecution submitJob(Job job, JobParameters parameters, Runnable onSubmissionFailed) {
        try {
            var execution = launcher.run(job, parameters);
            // A worker that started and failed quickly is still an accepted submission.
            if (execution.getStatus() == BatchStatus.FAILED && execution.getStartTime() == null) {
                throw new TaskRejectedException(
                        "Job submission failed: " + execution.getExitStatus().getExitDescription());
            }
            return execution;
        } catch (Exception error) {
            try {
                onSubmissionFailed.run();
            } catch (Exception callbackError) {
                if (callbackError != error) error.addSuppressed(callbackError);
            }
            throw new AppException(ErrorCode.SERVICE_UNAVAILABLE, "System is busy, try again later", error);
        }
    }
}
