package com.miniecommerce.debcred.app.job;

/**
 * Stable Spring Batch job and step names shared by both pipelines.
 */
public final class BalanceJobConstants {
    public static final String IMPORT_STEP = "importBalanceEntriesStep";
    public static final String IMPORT_JOB = "balanceImport";
    public static final String VALIDATION_JOB = "balanceImportValidation";
    public static final String VALIDATION_STEP = "validateBalanceImportStep";

    private BalanceJobConstants() {
    }
}
