package com.miniecommerce.transaction.adapter.outbound.rest;

import com.miniecommerce.transaction.adapter.outbound.client.AccountBalanceFeignClient;
import com.miniecommerce.transaction.app.port.outbound.client.AccountBalancePort;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.AccountCommand;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.AccountReply;
import com.miniecommerce.transaction.domain.enums.AccountAction;

import jakarta.validation.Validator;

import java.time.Duration;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Component
public class AccountBalanceFeignAdapter implements AccountBalancePort {
    private final AccountBalanceFeignClient client;
    private final Validator validator;

    public AccountBalanceFeignAdapter(AccountBalanceFeignClient client, Validator validator) {
        this.client = client;
        this.validator = validator;
    }

    @Override
    public Mono<AccountReply> executeBalanceCommand(AccountCommand command) {
        if (!validator.validate(command).isEmpty()) {
            throw new IllegalArgumentException("Invalid account command");
        }
        return Mono.fromCallable(() -> call(command))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(5))
                .switchIfEmpty(Mono.error(new IllegalStateException("Empty account response")))
                .map(reply -> validateReply(command, reply));
    }

    private AccountReply call(AccountCommand command) {
        if (command.action() == AccountAction.HOLD) {
            return client.reserveFunds(command.operationKey(), command);
        }
        return client.postOrReleaseReservedFunds(
                command.holdId(),
                command.action().suffix(),
                command.operationKey(),
                command);
    }

    private AccountReply validateReply(AccountCommand command, AccountReply reply) {
        if (reply.schemaVersion() != 1
                || !command.equals(reply.command())
                || !command.messageId().equals(reply.commandId())
                || !command.holdId().equals(reply.holdId())
                || !command.operationKey().equals(reply.operationKey())
                || !command.action().equals(reply.action())
                || (reply.succeeded()
                && reply.action() == AccountAction.POST
                && reply.ledgerTxnId() == null))
            throw new IllegalStateException("Account response does not match command");
        return reply;
    }
}
