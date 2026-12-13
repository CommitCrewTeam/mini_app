package com.miniecommerce.debcred.app.job;

import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class ApprovePollJob implements ApprovalJob {
    private final ApprovalJobSupport support;
    private final PlatformTransactionManager transactions;
    private final int batchSize;

    public ApprovePollJob(ApprovalJobSupport support, PlatformTransactionManager transactions,
            @Value("${app.approval.batch-size:200}") int batchSize) {
        if (batchSize < 1 || batchSize > 200) throw new IllegalArgumentException("Approval batch size must be 1..200");
        this.support = support;
        this.transactions = transactions;
        this.batchSize = batchSize;
    }

    @Override
    public String supportedMode() { return "poll"; }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command) {
        var context = support.startApproval(command);
        var job = support.createApprovalJob(context, "Poll", batchSize, transactions,
                rows -> support.queueApprovedEntries(rows, context));
        return support.executeApprovalJob(job, context, "Balance updates queued for polling");
    }
}
