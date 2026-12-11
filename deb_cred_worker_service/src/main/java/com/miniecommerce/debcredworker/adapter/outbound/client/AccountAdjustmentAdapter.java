package com.miniecommerce.debcredworker.adapter.outbound.client;

import com.miniecommerce.debcredworker.adapter.outbound.client.dto.AdjustmentCommandDto;
import com.miniecommerce.debcredworker.adapter.outbound.client.dto.AdjustmentReplyDto;
import com.miniecommerce.debcredworker.app.port.outbound.AccountAdjustmentPort;
import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentOutcome;
import com.miniecommerce.debcredworker.domain.event.BalanceUpdateCommand;
import org.springframework.stereotype.Component;

@Component
public class AccountAdjustmentAdapter implements AccountAdjustmentPort {

    private final AccountAdjustmentClient client;

    public AccountAdjustmentAdapter(AccountAdjustmentClient client) {
        this.client = client;
    }

    @Override
    public AdjustmentOutcome adjust(BalanceUpdateCommand command, String operationKey) {
        AdjustmentCommandDto body = new AdjustmentCommandDto(
                command.messageId(), operationKey, command.accountId(), command.direction(),
                command.amount(), command.currency(), command.schemaVersion());
        AdjustmentReplyDto reply = client.adjust(operationKey, body);
        if (reply == null) {
            throw new IllegalStateException("Empty account adjustment response");
        }
        return new AdjustmentOutcome(reply.succeeded(), reply.failureCode(), reply.balanceAfter());
    }
}
