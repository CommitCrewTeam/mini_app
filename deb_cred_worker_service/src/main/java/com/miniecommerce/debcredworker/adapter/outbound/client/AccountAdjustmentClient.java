package com.miniecommerce.debcredworker.adapter.outbound.client;

import com.miniecommerce.debcredworker.adapter.outbound.client.dto.AdjustmentCommandDto;
import com.miniecommerce.debcredworker.adapter.outbound.client.dto.AdjustmentReplyDto;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;

@FeignClient(name = "debcredworker-account", url = "${app.auth.url}")
public interface AccountAdjustmentClient {

    @PostMapping("/internal/v1/accounts/adjustments")
    AdjustmentReplyDto adjust(@RequestHeader("Idempotency-Key") String key,
                              @RequestBody AdjustmentCommandDto command);
}
