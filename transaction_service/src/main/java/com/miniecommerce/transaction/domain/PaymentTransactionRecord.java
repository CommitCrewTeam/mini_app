package com.miniecommerce.transaction.domain;

import com.miniecommerce.transaction.domain.PaymentTransactionPojo.*;
import com.miniecommerce.transaction.domain.enums.AccountAction;

public record PaymentTransactionRecord(
        PaymentCommand command,
        PaymentStatus status,
        String holdId,
        String ledgerTxnId,
        Long settlementAccount) {
    public AccountCommand buildBalanceCommand(String action) {
        return buildBalanceCommand(AccountAction.valueOf(action));
    }

    public AccountCommand buildBalanceCommand(AccountAction action) {
        String hold =
                java.util
                        .UUID
                        .nameUUIDFromBytes(
                                ("account-hold:" + command.orderId())
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .toString();
        String message =
                java.util
                        .UUID
                        .nameUUIDFromBytes(
                                ("account:" + command.orderId() + ":" + action.name())
                                        .getBytes(java.nio.charset.StandardCharsets.UTF_8))
                        .toString();
        return new AccountCommand(
                message,
                command.orderId() + ":" + action.suffix(),
                hold,
                command.orderId(),
                action,
                command.sourceAccount(),
                settlementAccount,
                command.amount(),
                command.currency(),
                1, command.sagaStepFail());
    }

    public PaymentView toPaymentView() {
        return new PaymentView(command.orderId(), status, holdId, ledgerTxnId);
    }
}
