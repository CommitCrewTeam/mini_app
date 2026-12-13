package com.miniecommerce.debcred.app.port.outbound;

import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

public interface BalanceUpdateEntryRepositoryPort {

    /** Persists freshly parsed rows as INVALID or PENDING_VALIDATION. */
    void saveImportedEntries(Long importId, List<? extends BalanceUpdateEntry> entries);

    List<BalanceUpdateEntry> findPage(Long importId, int page, int size);

    /** Pending rows for one validation chunk. */
    List<BalanceUpdateEntry> findPendingValidationEntries(Long importId, int size);

    List<BalanceUpdateEntry> findApprovableEntries(Long importId, int size);

    long countByImportId(Long importId);

    long countApprovableEntries(Long importId);

    long countPendingValidationEntries(Long importId);

    /** fake_key values that appear more than once; checked per validation batch. */
    Set<String> findDuplicateFakeKeys(Long importId, Collection<String> fakeKeys);

    void saveImportValidationResults(List<? extends BalanceUpdateEntry> entries);

    List<BalanceUpdateEntry> saveApprovalEntryChanges(List<BalanceUpdateEntry> entries);


    BalanceUpdateApprovalSummary summarizeStatuses(Long importId);

    /** Status counts for several imports in one query, keyed by import id. */
    Map<Long, BalanceUpdateApprovalSummary> summarizeStatusesByImportIds(Collection<Long> importIds);

}
