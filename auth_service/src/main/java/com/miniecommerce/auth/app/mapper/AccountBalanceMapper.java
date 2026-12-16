package com.miniecommerce.auth.app.mapper;

import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentOutcome;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommandOutcome;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentReply;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountReply;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface AccountBalanceMapper {

    @Mapping(target = "messageId", source = "command.messageId")
    @Mapping(target = "commandId", source = "outcome.commandId")
    @Mapping(target = "operationKey", source = "command.operationKey")
    @Mapping(target = "accountId", source = "command.accountId")
    @Mapping(target = "direction", source = "command.direction")
    @Mapping(target = "succeeded", expression = "java(outcome.balanceResult().failureCode() == null)")
    @Mapping(target = "failureCode", source = "outcome.balanceResult.failureCode")
    @Mapping(target = "balanceAfter", source = "outcome.balanceResult.balanceAfter")
    @Mapping(target = "ledgerTxnId", source = "outcome.ledgerTxnId")
    @Mapping(target = "schemaVersion", constant = "1")
    AccountAdjustmentReply toAdjustmentReply(AccountAdjustmentCommand command, AccountAdjustmentOutcome outcome);

    @Mapping(target = "messageId", source = "command.messageId")
    @Mapping(target = "commandId", source = "commandId")
    @Mapping(target = "operationKey", source = "command.operationKey")
    @Mapping(target = "holdId", source = "command.holdId")
    @Mapping(target = "action", source = "command.action")
    @Mapping(target = "succeeded", source = "outcome.succeeded")
    @Mapping(target = "failureCode", source = "outcome.failureCode")
    @Mapping(target = "sourceBalance", source = "outcome.sourceBalance")
    @Mapping(target = "settlementBalance", source = "outcome.settlementBalance")
    @Mapping(target = "schemaVersion", constant = "1")
    @Mapping(target = "command", source = "command")
    @Mapping(target = "ledgerTxnId", source = "outcome.ledgerTxnId")
    AccountReply toReply(AccountCommand command, String commandId, AccountCommandOutcome outcome);
}
