package com.miniecommerce.common.batch;

import com.miniecommerce.common.storage.FileUtil;
import java.nio.file.Path;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.batch.core.StepExecution;
import org.springframework.batch.core.StepExecutionListener;
import org.springframework.core.NestedExceptionUtils;

/** Spring Batch glue only: services pass callbacks, this class handles the execution types. */
public final class SpringBatchSupport {
    private SpringBatchSupport() { }

    /**
     * Marks a step as FAILED, records the cause and returns the matching exit status.
     * Use it from a {@link StepExecutionListener} to stop a job without throwing.
     */
    public static ExitStatus markStepFailed(StepExecution execution, String message) {
        execution.addFailureException(new IllegalStateException(message));
        execution.setStatus(BatchStatus.FAILED);
        return ExitStatus.FAILED.addExitDescription(message);
    }

    /** After the step ends, marks it as FAILED with {@code message} if {@code guard} matches. */
    public static StepExecutionListener failAfterStepIf(Predicate<StepExecution> guard,
            String message) {
        return new StepExecutionListener() {
            @Override
            public ExitStatus afterStep(StepExecution execution) {
                return guard.test(execution) ? markStepFailed(execution, message) : null;
            }
        };
    }

    /** Runs the business side effect when the job ends. */
    public static JobExecutionListener afterJobFactory(Consumer<JobExecution> callback) {
        return new JobExecutionListener() {
            @Override
            public void afterJob(JobExecution execution) {
                callback.accept(execution);
            }
        };
    }



    public static boolean isJobCompleted(JobExecution execution) {
        return execution.getStatus() == BatchStatus.COMPLETED;
    }

    /** Most specific failure cause recorded on the job, or a generic fallback. */
    public static String getFailureMessage(JobExecution execution) {
        return execution.getAllFailureExceptions().stream().findFirst()
                .map(NestedExceptionUtils::getMostSpecificCause)
                .map(error -> error.getMessage() == null
                        ? error.getClass().getSimpleName() : error.getMessage())
                .orElse("Batch job did not complete");
    }

    public static boolean isStepCompleted(JobExecution execution, String stepName) {
        return execution.getStepExecutions().stream()
                .anyMatch(step -> stepName.equals(step.getStepName())
                        && step.getStatus() == BatchStatus.COMPLETED);
    }

    /** Validates a configured chunk size; batch writers are bounded on purpose. */
    public static int requireBatchSize(int size, int max) {
        if (size < 1 || size > max) {
            throw new IllegalArgumentException("Batch size must be 1.." + max);
        }
        return size;
    }

    /** Owns staged input files after submission is attempted. */
    public static final class BatchFileLifecycle {
        private final FileUtil files;

        public BatchFileLifecycle(FileUtil files) {
            this.files = files;
        }

        public Runnable onSubmissionFailed(Path inputFile, Runnable saveFailure) {
            return () -> finish(inputFile == null ? null : inputFile.toString(), saveFailure);
        }

        public void afterJob(JobExecution execution, Runnable saveResult) {
            finish(execution.getJobParameters().getString("inputFile"), saveResult);
        }

        private void finish(String inputFile, Runnable saveResult) {
            try {
                saveResult.run();
            } finally {
                files.deleteQuietly(inputFile);
            }
        }
    }

    /**
     * Guards for bad input: an edge case stops the run and is reported through the job error
     * callback, instead of being skipped silently. Built on the generic helpers above.
     */
    public static final class EdgeCaseHandler {
        private EdgeCaseHandler() { }

        /** Fails a completed step that read no rows at all, i.e. the file had no data rows. */
        public static StepExecutionListener failStepWhenNoData(String message) {
            return SpringBatchSupport.failAfterStepIf(
                    execution -> execution.getStatus() == BatchStatus.COMPLETED
                            && execution.getReadCount() == 0, message);
        }
    }
}
