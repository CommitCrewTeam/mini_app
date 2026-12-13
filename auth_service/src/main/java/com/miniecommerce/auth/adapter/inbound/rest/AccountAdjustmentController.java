package com.miniecommerce.auth.adapter.inbound.rest;

import com.miniecommerce.auth.app.service.AccountBalanceService;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentCommand;
import com.miniecommerce.auth.domain.AccountPaymentPojo.AccountAdjustmentReply;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Internal single-account debit/credit endpoint used by deb_cred_worker_service. Business
 * rejections (missing account, insufficient funds) are returned as a reply with
 * {@code succeeded=false}; only malformed commands raise an HTTP error.
 */
@RestController
@RequestMapping("/internal/v1/accounts/adjustments")
public class AccountAdjustmentController {
    private final AccountBalanceService service;

    public AccountAdjustmentController(AccountBalanceService service) {
        this.service = service;
    }

    @PostMapping
    public AccountAdjustmentReply adjust(
            @RequestHeader("Idempotency-Key") String key, @RequestBody AccountAdjustmentCommand command) {
        if (command.operationKey() == null || !key.equals(command.operationKey())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Idempotency-Key must match operationKey");
        }
        try {
            return service.executeAdjustment(command);
        } catch (IllegalArgumentException error) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, error.getMessage(), error);
        }
    }
}
