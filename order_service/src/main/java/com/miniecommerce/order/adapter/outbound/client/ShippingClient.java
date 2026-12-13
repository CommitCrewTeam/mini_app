package com.miniecommerce.order.adapter.outbound.client;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.outbound.client.dto.ShippingMethodDto;

import java.util.List;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "order-shipping", url = "${app.shipping.url}")
public interface ShippingClient {
    @GetMapping("/api/v1/shipping-methods")
    ApiResponse<List<ShippingMethodDto>> findActive();
}
