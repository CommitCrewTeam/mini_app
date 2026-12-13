package com.miniecommerce.transaction.adapter.outbound.rest;

import com.miniecommerce.transaction.adapter.outbound.client.AccountBalanceFeignClient;
import com.miniecommerce.transaction.app.port.outbound.client.AccountBalancePort;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.AccountCommand;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.AccountReply;

import java.time.Duration;
import java.util.Locale;

import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

@Component
public class AccountBalanceFeignAdapter implements AccountBalancePort {
    private final AccountBalanceFeignClient client;

    public AccountBalanceFeignAdapter(AccountBalanceFeignClient client) {
        this.client = client;
    }

    @Override
    public Mono<AccountReply> executeBalanceCommand(AccountCommand command) {
        command.validate();
        return Mono.fromCallable(() -> call(command))
                .subscribeOn(Schedulers.boundedElastic())
                .timeout(Duration.ofSeconds(5))
                .switchIfEmpty(Mono.error(new IllegalStateException("Empty account response")))
                .map(reply -> validateReply(command, reply));
    }

    private AccountReply call(AccountCommand command) {
        if ("HOLD".equals(command.action())) {
            return client.reserveFunds(command.operationKey(), command);
        }
        return client.postOrReleaseReservedFunds(
                command.holdId(),
                command.action().toLowerCase(Locale.ROOT),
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
                && "POST".equals(reply.action())
                && reply.ledgerTxnId() == null))
            throw new IllegalStateException("Account response does not match command");
        return reply;
    }
}
