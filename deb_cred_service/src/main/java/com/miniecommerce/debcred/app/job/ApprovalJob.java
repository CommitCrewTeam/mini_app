package com.miniecommerce.debcred.app.job;

import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;

public interface ApprovalJob {
    String supportedMode();

    BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command);
}
