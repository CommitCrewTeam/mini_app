package com.miniecommerce.debcred.app.job;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;
import com.miniecommerce.common.anotation.flow.FlowNext;
import com.miniecommerce.common.anotation.flow.FlowStep;
import com.miniecommerce.common.anotation.flow.FlowTransport;
import com.miniecommerce.debcred.app.command.ApproveBalanceUpdateCommand;
import com.miniecommerce.debcred.app.port.outbound.BalanceUpdateOutboxPort;
import com.miniecommerce.debcred.domain.BalanceUpdatePojo.BalanceUpdateApprovalResult;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
@KeyTakeWay(type = KeyTakeWayType.FLOW,
        message = "Mode outbox: approve inserts QUEUED entries and outbox rows in the same transaction. BalanceUpdateOutboxRelay claims PENDING rows later and publishes them to Kafka with retry.")
public class ApproveOutboxJob implements ApprovalJob {
    private final ApprovalJobSupport support;
    private final int batchSize;
    private final BalanceUpdateOutboxPort outbox;

    public ApproveOutboxJob(ApprovalJobSupport support, BalanceUpdateOutboxPort outbox,
                            @Value("${app.approval.batch-size:100}") int batchSize) {
        if (batchSize < 1 || batchSize > 200) throw new IllegalArgumentException("Approval batch size must be 1..200");
        this.support = support;
        this.outbox = outbox;
        this.batchSize = batchSize;
    }

    @Override
    public String supportedMode() {
        return "outbox";
    }

    @Override
    @FlowStep(flow = "balance_update_approval", id = "debcred.approve.outbox",
            next = @FlowNext(step = "debcred.outbox.relay", via = FlowTransport.LOCAL,
                    when = "mode=outbox; outbox row committed with the QUEUED transition"))
    public BalanceUpdateApprovalResult approve(ApproveBalanceUpdateCommand command) {
        return support.runApproval(command, batchSize, outbox::enqueue,
                "Balance updates saved to outbox for Kafka delivery");
    }
}
