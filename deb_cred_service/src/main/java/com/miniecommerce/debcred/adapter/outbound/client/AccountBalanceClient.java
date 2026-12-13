package com.miniecommerce.debcred.adapter.outbound.client;

import com.miniecommerce.debcred.adapter.outbound.client.dto.AccountBalanceViewDto;

import java.util.List;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "debcred-account", url = "${app.auth.url}")
public interface AccountBalanceClient {

    /**
     * {@code accountIds} is a comma-separated list; the auth service splits it.
     */
    @GetMapping("/internal/v1/accounts/balances")
    List<AccountBalanceViewDto> getBalances(@RequestParam("accountIds") String accountIds);
}
