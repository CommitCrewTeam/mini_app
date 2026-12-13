package com.miniecommerce.order.adapter.outbound.client;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.outbound.client.dto.PaymentMethodDto;

import java.util.List;

import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "order-payment-method", url = "${app.payment.url}")
public interface PaymentMethodClient {
    @GetMapping("/api/v1/payment-methods")
    ApiResponse<List<PaymentMethodDto>> findActive();
}
