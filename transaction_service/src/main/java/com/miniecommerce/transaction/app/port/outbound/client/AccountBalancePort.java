package com.miniecommerce.transaction.app.port.outbound.client;

import com.miniecommerce.transaction.domain.PaymentTransactionPojo.AccountCommand;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.AccountReply;
import reactor.core.publisher.Mono;

public interface AccountBalancePort {
    Mono<AccountReply> executeBalanceCommand(AccountCommand command);
}
