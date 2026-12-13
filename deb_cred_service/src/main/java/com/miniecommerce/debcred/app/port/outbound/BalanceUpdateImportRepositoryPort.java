package com.miniecommerce.debcred.app.port.outbound;

import com.miniecommerce.common.query.Filter;
import com.miniecommerce.debcred.domain.BalanceUpdateImport;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateImportStatus;

import java.util.List;
import java.util.Optional;

public interface BalanceUpdateImportRepositoryPort {

    BalanceUpdateImport save(BalanceUpdateImport balanceUpdateImport);

    /**
     * Atomically moves a retryable import to VALIDATE_IN_PROGRESS; false when it is not claimable.
     */
    boolean claimForValidation(Long id);

    /**
     * Marks a still-running validation as failed without loading the import.
     */
    boolean markValidationFailedIfInProgress(Long id, String error);

    /**
     * Saves the validation outcome only if the running import still has the expected version.
     */
    boolean finishValidationIfVersionMatches(Long id, Long version, BalanceUpdateImportStatus status, String error);

    /**
     * Atomically moves a VALIDATE_SUCCEEDED import to APPROVE_IN_PROGRESS; false when it is not claimable.
     */
    boolean claimImportForApproval(BalanceUpdateImport header);

    Optional<BalanceUpdateImport> findById(Long id);

    List<BalanceUpdateImport> findPage(List<Filter> filters, int page, int size);

    long count(List<Filter> filters);
}
