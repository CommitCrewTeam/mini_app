package com.miniecommerce.transaction.adapter.outbound.client;

import com.miniecommerce.transaction.domain.PaymentTransactionPojo.AccountCommand;
import com.miniecommerce.transaction.domain.PaymentTransactionPojo.AccountReply;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "transaction-account", url = "${app.account.url}")
public interface AccountBalanceFeignClient {

    @PostMapping("/internal/v1/accounts/holds")
    AccountReply reserveFunds(
            @RequestHeader("Idempotency-Key") String key, @RequestBody AccountCommand command);

    @PostMapping("/internal/v1/accounts/holds/{holdId}/{action}")
    AccountReply postOrReleaseReservedFunds(
            @PathVariable("holdId") String holdId,
            @PathVariable("action") String action,
            @RequestHeader("Idempotency-Key") String key,
            @RequestBody AccountCommand command);
}
