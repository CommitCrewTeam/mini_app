package com.miniecommerce.auth.adapter.inbound.rest;

import com.miniecommerce.auth.app.service.AccountBalanceService;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountReply;
import com.miniecommerce.auth.domain.enums.AccountAction;

import java.util.Locale;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/internal/v1/accounts/holds")
public class AccountBalanceController {
    private final AccountBalanceService service;

    public AccountBalanceController(AccountBalanceService service) {
        this.service = service;
    }

    @PostMapping
    public AccountReply reserveFunds(
            @RequestHeader("Idempotency-Key") String key, @RequestBody AccountCommand command) {
        if (command.action() != AccountAction.HOLD || !key.equals(command.operationKey()))
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Expected HOLD with matching idempotency key");
        return executeBalanceCommand(command);
    }

    @PostMapping("/{id}/{action}")
    public AccountReply postOrReleaseReservedFunds(
            @PathVariable String id,
            @PathVariable String action,
            @RequestHeader("Idempotency-Key") String key,
            @RequestBody AccountCommand command) {
        AccountAction expected;
        try {
            expected = AccountAction.valueOf(action.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid settlement command", error);
        }
        if (expected == AccountAction.HOLD
                || !id.equals(command.holdId())
                || expected != command.action()
                || !key.equals(command.operationKey()))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid settlement command");
        return executeBalanceCommand(command);
    }

    private AccountReply executeBalanceCommand(AccountCommand command) {
        try {
            return service.executeBalanceCommand(command);
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, error.getMessage(), error);
        }
    }
}
