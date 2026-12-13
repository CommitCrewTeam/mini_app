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

/**
 * Spring Batch callbacks and execution helpers, grouped by step and job scope.
 */
public final class SpringBatchSupport {
    private SpringBatchSupport() {
    }

    /**
     * Step configuration, status inspection and afterStep callbacks.
     */
    public static final class StepLifeCycle {
        private StepLifeCycle() {
        }

        /**
         * Looks up the named step's completion status within a job execution.
         */
        public static boolean isStepCompleted(JobExecution execution, String stepName) {
            return execution.getStepExecutions().stream()
                    .anyMatch(step -> stepName.equals(step.getStepName())
                            && step.getStatus() == BatchStatus.COMPLETED);
        }

    }

    /**
     * Job status inspection and afterJob callbacks.
     */
    public static final class JobLifeCycle {
        private JobLifeCycle() {
        }

        /**
         * Creates a listener that runs the callback after the job ends.
         */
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

        /**
         * Most specific failure recorded on the job, or a generic fallback.
         */
        public static String getJobFailureMessage(JobExecution execution) {
            return execution.getAllFailureExceptions().stream().findFirst()
                    .map(NestedExceptionUtils::getMostSpecificCause)
                    .map(error -> error.getMessage() == null
                            ? error.getClass().getSimpleName() : error.getMessage())
                    .orElse("Batch job did not complete");
        }
    }

    /**
     * Owns staged input files after submission is attempted.
     */
    public static final class BatchFileLifecycle {
        private final FileUtil files;

        public BatchFileLifecycle(FileUtil files) {
            this.files = files;
        }

        /**
         * Creates a failure callback that saves the failure and always deletes the staged file.
         */
        public Runnable createSubmissionFailureHandler(Path inputFile, Runnable saveFailure) {
            return () -> saveResultAndDeleteInputFile(inputFile == null ? null : inputFile.toString(), saveFailure);
        }

        /**
         * Saves the job result and deletes its input file even if saving throws.
         */
        public void saveJobResultAndDeleteInputFile(JobExecution execution, Runnable saveResult) {
            saveResultAndDeleteInputFile(execution.getJobParameters().getString("inputFile"), saveResult);
        }

        private void saveResultAndDeleteInputFile(String inputFile, Runnable saveResult) {
            try {
                saveResult.run();
            } finally {
                files.deleteQuietly(inputFile);
            }
        }
    }

}
