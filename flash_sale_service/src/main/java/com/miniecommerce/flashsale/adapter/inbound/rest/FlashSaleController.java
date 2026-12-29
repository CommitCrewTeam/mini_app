package com.miniecommerce.flashsale.adapter.inbound.rest;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.flashsale.app.command.BuyFlashSaleCommand;
import com.miniecommerce.flashsale.app.port.inbound.FlashSaleUseCase;
import com.miniecommerce.flashsale.domain.Campaign;
import com.miniecommerce.flashsale.domain.Reservation;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/v1/flash-sales")
public class FlashSaleController {
    private final FlashSaleUseCase useCase;

    public FlashSaleController(FlashSaleUseCase useCase) {
        this.useCase = useCase;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<ApiResponse<Campaign>> create(@Valid @RequestBody CreateCampaignRequest request) {
        return useCase.create(new Campaign(UUID.randomUUID(), request.phoneId(), request.unitPrice(), request.quota(),
                        request.perCustomerLimit(), request.startsAt(), request.endsAt()))
                .map(ApiResponse::success);
    }

    @GetMapping("/{campaignId}")
    public Mono<ApiResponse<Campaign>> campaign(@PathVariable UUID campaignId) {
        return useCase.campaign(campaignId).map(ApiResponse::success);
    }

    @PostMapping("/{campaignId}/purchases")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Mono<ApiResponse<Reservation>> buy(@PathVariable UUID campaignId,
            @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody BuyRequest request) {
        return useCase.buy(new BuyFlashSaleCommand(campaignId, request.accountId(), request.quantity(), key))
                .map(ApiResponse::success);
    }

    @GetMapping("/purchases/{id}")
    public Mono<ApiResponse<Reservation>> reservation(@PathVariable UUID id, @RequestParam long accountId) {
        return useCase.reservation(id, accountId).map(ApiResponse::success);
    }

    public record CreateCampaignRequest(@Positive long phoneId, @Positive long unitPrice, @Positive int quota,
            @Positive int perCustomerLimit, @NotNull Instant startsAt, @NotNull Instant endsAt) { }
    public record BuyRequest(@Positive long accountId, @Positive int quantity) { }
}
