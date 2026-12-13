package com.miniecommerce.order.app.job;

import com.miniecommerce.common.batch.SpringBatchSupport;
import org.springframework.batch.core.JobExecution;

public final class OrderBatchImportUtils {
    private OrderBatchImportUtils() {}

    public static final String UPLOAD_JOB = "orderBatchUploadJob";
    public static final String UPLOAD_STEP = "orderBatchUploadStep";
    public static final String APPROVE_JOB = "orderBatchApproveJob";
    public static final String APPROVE_STEP = "orderBatchApproveStep";

    public static boolean isStepCompleted(JobExecution execution, String stepName) {
        return SpringBatchSupport.isStepCompleted(execution, stepName);
    }
}
