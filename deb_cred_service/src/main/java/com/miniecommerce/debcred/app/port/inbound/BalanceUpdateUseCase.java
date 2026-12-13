package com.miniecommerce.debcred.app.port.inbound;

import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.command.ImportBalanceUpdatesCommand;
import com.miniecommerce.debcred.app.command.ListBalanceUpdatesCommand;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateDetail;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdatePage;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateStat;

public interface BalanceUpdateUseCase {

    /**
     * Synchronously parses, validates and persists the upload; returns the import id.
     */
    Long importFile(ImportBalanceUpdatesCommand command);

    /**
     * Re-runs account validation for an import whose entries are already stored.
     */
    Long validate(Long importId);

    /**
     * Re-checks live balance versions and queues execute commands; expected rejections are returned.
     */
    BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command);

    BalanceUpdateDetail getDetail(Long importId, int page, int size);

    BalanceUpdateStat getStat(Long importId);

    BalanceUpdatePage list(ListBalanceUpdatesCommand command);
}
