package com.miniecommerce.debcredworker.adapter.inbound.rest;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.debcredworker.app.port.inbound.ApplyBalanceUpdateUseCase;
import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentAttemptPage;
import com.miniecommerce.debcredworker.domain.DebCredWorkerPojo.AdjustmentAttemptView;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only view of what the worker did with each coordinated entry.
 */
@RestController
@RequestMapping("/api/v1/balance-updates/attempts")
public class AdjustmentAttemptController {
    private final ApplyBalanceUpdateUseCase useCase;

    public AdjustmentAttemptController(ApplyBalanceUpdateUseCase useCase) {
        this.useCase = useCase;
    }

    @GetMapping("/{entryId}")
    public ApiResponse<AdjustmentAttemptView> get(@PathVariable Long entryId) {
        return ApiResponse.success(useCase.get(entryId), "Adjustment attempt retrieved");
    }

    @GetMapping
    public ApiResponse<AdjustmentAttemptPage> list(@RequestParam Long importId,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(useCase.listByImport(importId, page, size),
                "Adjustment attempts retrieved");
    }
}
