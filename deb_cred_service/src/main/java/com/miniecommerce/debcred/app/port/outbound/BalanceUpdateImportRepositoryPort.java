package com.miniecommerce.debcred.app.port.outbound;

import com.miniecommerce.common.query.Filter;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalOutcome;

import java.util.List;
import java.util.Optional;

public interface BalanceUpdateImportRepositoryPort {

    BalanceUpdateImport save(BalanceUpdateImport balanceUpdateImport);

    /**
     * Atomically moves a retryable import to VALIDATE_IN_PROGRESS; false when it is not claimable.
     */
    boolean claimForValidation(Long id);

    /**
     * Marks a still-uploading import as failed without loading it.
     */
    void markUploadFailed(Long id, String error);

    /**
     * Marks a still-running validation as failed without loading the import.
     */
    boolean markValidationFailedIfInProgress(Long id, String error);

    /**
     * Ends validation of an import in one statement; the entry table alone decides the outcome.
     */
    void finishValidation(Long id);

    /**
     * Atomically moves a VALIDATE_SUCCEEDED or VALIDATE_FAILED import to APPROVE_IN_PROGRESS; false when it is not claimable.
     */
    boolean claimImportForApproval(BalanceUpdateImport header);

    void recordApprovalError(Long id, String error);

    /**
     * Counts the entries, decides the final status and writes it in one statement, only while the
     * import is APPROVE_IN_PROGRESS. Empty when the import is no longer under approval.
     */
    Optional<BalanceUpdateApprovalOutcome> finishApproval(Long id);

    Optional<BalanceUpdateImport> findById(Long id);

    List<BalanceUpdateImport> findPage(List<Filter> filters, int page, int size);

    long count(List<Filter> filters);
}
