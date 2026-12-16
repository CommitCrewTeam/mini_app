package com.miniecommerce.debcred.app.job;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@KeyTakeWay(type = KeyTakeWayType.FLOW,
        message = "Mode poll: approve only marks entries QUEUED in the shared DB. No Kafka or outbox write; the worker poll scheduler reads QUEUED rows and calls account_service directly.")
public class ApprovePollJob implements ApprovalJob {
    private final ApprovalJobSupport support;
    private final int batchSize;

    public ApprovePollJob(ApprovalJobSupport support,
                          @Value("${app.approval.batch-size:100}") int batchSize) {
        if (batchSize < 1 || batchSize > 200) throw new IllegalArgumentException("Approval batch size must be 1..200");
        this.support = support;
        this.batchSize = batchSize;
    }

    @Override
    public String supportedMode() {
        return "poll";
    }

    @Override
    @FlowStep(flow = "balance_update_approval", id = "debcred.approve.poll",
            next = @FlowNext(step = "debcred.worker.poll", via = FlowTransport.SCHEDULED,
                    when = "mode=poll; worker polls QUEUED rows from the shared DB"))
    public BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command) {
        return support.runApproval(command, batchSize, entry -> {
            // The polling worker reads QUEUED entries directly from the shared DB.
        }, "Balance updates queued for polling");
    }
}
