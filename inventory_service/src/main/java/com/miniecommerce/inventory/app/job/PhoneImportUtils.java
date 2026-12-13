package com.miniecommerce.inventory.app.job;

/**
 * Shared names for phone import jobs.
 */
public final class PhoneImportUtils {
    private PhoneImportUtils() {
    }

    public static final String UPLOAD_JOB = "phoneUploadJob";
    public static final String VALIDATE_JOB = "phoneValidateJob";
    public static final String APPROVE_JOB = "phoneApproveJob";

    public static final String UPLOAD_STEP = "phoneUploadStep";
    public static final String VALIDATE_STEP = "phoneImportValidateStep";
    public static final String APPROVE_STEP = "phoneApprovalStep";

}
