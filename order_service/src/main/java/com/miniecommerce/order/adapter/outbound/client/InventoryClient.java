package com.miniecommerce.order.adapter.outbound.client;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.outbound.client.dto.PhoneDto;
import com.miniecommerce.order.adapter.outbound.client.dto.StockReservationResponse;
import com.miniecommerce.order.domain.OrderFlowPojo.ReserveStockCommand;

import java.util.List;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;

@FeignClient(name = "order-inventory", url = "${app.inventory.url}")
public interface InventoryClient {
    @GetMapping("/api/v1/phones/by-ids")
    ApiResponse<List<PhoneDto>> getPhones(@RequestParam("ids") String ids);

    /**
     * Synchronous stock reservation. The inventory service replies RESERVED or REJECTED.
     */
    @PostMapping("/internal/v1/stock-reservations")
    StockReservationResponse reserveStock(@RequestBody ReserveStockCommand command);

    /**
     * Keeps the reserved stock after a successful payment. Idempotent.
     */
    @PostMapping("/internal/v1/stock-reservations/{orderId}/commit")
    StockReservationResponse commitStock(@PathVariable("orderId") Long orderId);

    /**
     * Returns the reserved stock after a failed payment or cancellation. Idempotent.
     */
    @PostMapping("/internal/v1/stock-reservations/{orderId}/release")
    StockReservationResponse releaseStock(@PathVariable("orderId") Long orderId);
}
