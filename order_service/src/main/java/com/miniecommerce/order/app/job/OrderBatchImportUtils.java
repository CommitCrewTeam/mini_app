package com.miniecommerce.order.app.job;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;

public final class OrderBatchImportUtils {
    private OrderBatchImportUtils() {}

    public static final String UPLOAD_JOB = "orderBatchUploadJob";
    public static final String UPLOAD_STEP = "orderBatchUploadStep";
    public static final String APPROVE_JOB = "orderBatchApproveJob";
    public static final String APPROVE_STEP = "orderBatchApproveStep";

    public static boolean stepCompleted(JobExecution execution, String stepName) {
        return execution.getStepExecutions().stream()
                .anyMatch(step -> stepName.equals(step.getStepName())
                        && step.getStatus() == BatchStatus.COMPLETED);
    }
}
