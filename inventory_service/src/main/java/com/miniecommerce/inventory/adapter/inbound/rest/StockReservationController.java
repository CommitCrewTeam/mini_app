package com.miniecommerce.inventory.adapter.inbound.rest;

import com.miniecommerce.inventory.adapter.inbound.rest.dto.StockReservationResponse;
import com.miniecommerce.inventory.app.service.ReserveStockService;
import com.miniecommerce.inventory.app.service.StockReservationSettlementService;
import com.miniecommerce.inventory.domain.InventoryFlowPojo.ReserveStockCommand;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/internal/v1/stock-reservations")
public class StockReservationController {
    private final ReserveStockService reserveStockService;
    private final StockReservationSettlementService settlementService;

    public StockReservationController(
            ReserveStockService reserveStockService,
            StockReservationSettlementService settlementService) {
        this.reserveStockService = reserveStockService;
        this.settlementService = settlementService;
    }

    @PostMapping
    public Mono<StockReservationResponse> reserve(@RequestBody ReserveStockCommand command) {
        return reserveStockService.reserve(command).map(StockReservationResponse::new);
    }

    @PostMapping("/{orderId}/commit")
    public Mono<StockReservationResponse> commit(@PathVariable String orderId) {
        return settlementService.commit(orderId).map(StockReservationResponse::new);
    }

    @PostMapping("/{orderId}/release")
    public Mono<StockReservationResponse> release(@PathVariable String orderId) {
        return settlementService.release(orderId).map(StockReservationResponse::new);
    }
}
