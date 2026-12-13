package com.miniecommerce.debcred.app.job;

import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import org.springframework.batch.support.transaction.ResourcelessTransactionManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class ApprovePollJob implements ApprovalJob {
    private final ApprovalJobSupport support;
    private final int batchSize;

    public ApprovePollJob(ApprovalJobSupport support,
                          @Value("${app.approval.batch-size:200}") int batchSize) {
        if (batchSize < 1 || batchSize > 200) throw new IllegalArgumentException("Approval batch size must be 1..200");
        this.support = support;
        this.batchSize = batchSize;
    }

    @Override
    public String supportedMode() {
        return "poll";
    }

    @Override
    public BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command) {
        var context = support.startApproval(command);
        // Spring Batch steps must not own the database transaction; TransactionRunner does.
        var job = support.createApprovalJob(context, "Poll", batchSize,
                new ResourcelessTransactionManager(),
                rows -> support.queueApprovedEntries(rows, context));
        return support.executeApprovalJob(job, context, "Balance updates queued for polling");
    }
}
