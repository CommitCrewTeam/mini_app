package com.miniecommerce.shipping.adapter.inbound.rest;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShipmentEntity;
import com.miniecommerce.shipping.app.service.ShipmentService;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/v1/shipments")
public class ShipmentController {

    private final ShipmentService shipmentService;

    public ShipmentController(ShipmentService shipmentService) {
        this.shipmentService = shipmentService;
    }

    @GetMapping("/{id}")
    public ApiResponse<ShipmentEntity> getById(@PathVariable Long id) {
        return shipmentService.getById(id)
                .map(ApiResponse::success)
                .orElseGet(() -> ApiResponse.<ShipmentEntity>error("NOT_FOUND", "Shipment not found"));
    }

    @GetMapping
    public ApiResponse<List<ShipmentEntity>> listByOrderId(@RequestParam(required = false) Long orderId) {
        if (orderId == null) {
            return ApiResponse.success(List.of());
        }
        return ApiResponse.success(shipmentService.findByOrderId(orderId));
    }
}
