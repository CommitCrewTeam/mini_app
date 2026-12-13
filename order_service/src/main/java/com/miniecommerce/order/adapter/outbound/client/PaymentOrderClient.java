package com.miniecommerce.order.adapter.outbound.client;

import com.miniecommerce.order.domain.OrderFlowPojo.PaymentView;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;

@FeignClient(name = "order-payment-order", url = "${app.payment-order.url}")
public interface PaymentOrderClient {
    @GetMapping("/internal/v1/payment-orders/{id}")
    PaymentView findPaymentByOrderId(@PathVariable("id") Long id);
}
