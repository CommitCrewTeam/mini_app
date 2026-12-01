package com.miniecommerce.order.adapter.outbound.client;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.outbound.client.dto.PhoneDto;
import java.util.List;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "order-inventory", url = "${app.inventory.url}")
public interface InventoryClient {
  @GetMapping("/api/v1/phones/by-ids")
  ApiResponse<List<PhoneDto>> getPhones(@RequestParam("ids") String ids);
}
