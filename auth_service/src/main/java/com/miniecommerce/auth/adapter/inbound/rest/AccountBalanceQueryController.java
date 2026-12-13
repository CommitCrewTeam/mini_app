package com.miniecommerce.auth.adapter.inbound.rest;

import com.miniecommerce.auth.app.service.AccountBalanceService;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountBalanceView;

import java.util.Arrays;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal read-only account balance snapshots for downstream import/approval flows.
 */
@RestController
@RequestMapping("/internal/v1/accounts/balances")
public class AccountBalanceQueryController {
    private final AccountBalanceService service;

    public AccountBalanceQueryController(AccountBalanceService service) {
        this.service = service;
    }

    /**
     * {@code accountIds} is a comma-separated list to keep the internal GET easy to page.
     */
    @GetMapping
    public List<AccountBalanceView> balances(@RequestParam("accountIds") String accountIds) {
        List<Long> ids = Arrays.stream(accountIds.split(","))
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .map(Long::valueOf)
                .distinct()
                .toList();
        return service.findBalances(ids);
    }
}
