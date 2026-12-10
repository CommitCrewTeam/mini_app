package com.miniecommerce.debcred.app.port.outbound;

import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalSummary;
import com.miniecommerce.debcred.domain.enums.BalanceUpdateEntryStatus;
import java.util.List;

public interface BalanceUpdateEntryRepositoryPort {

    void saveAll(Long importId, List<BalanceUpdateEntry> entries);

    List<BalanceUpdateEntry> findPage(Long importId, int page, int size);

    long countByImportId(Long importId);

    /** Returns VALID and WARNING entries; these are the only rows approval may queue. */
    List<BalanceUpdateEntry> findApprovable(Long importId);

    BalanceUpdateApprovalSummary summarizeForApproval(Long importId);

    BalanceUpdateApprovalSummary summarizeStatuses(Long importId);

    List<BalanceUpdateEntryStatus> approvableStatuses();
}
