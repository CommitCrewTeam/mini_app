package com.miniecommerce.flashsale.adapter.outbound.client;

import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.flashsale.app.port.outbound.FlashSaleOrderPort;
import com.miniecommerce.flashsale.domain.Reservation;
import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

@Component
public class FlashSaleOrderAdapter implements FlashSaleOrderPort {
    private final WebClient client;

    public FlashSaleOrderAdapter(WebClient.Builder builder, @Value("${app.order.url}") String url) {
        this.client = builder.baseUrl(url).build();
    }

    public Mono<OrderResult> placeOrResume(Reservation reservation) {
        var request = new OrderRequest(reservation.customerId(), 0,
                List.of(new Item(Long.toString(reservation.phoneId()), reservation.quantity(), reservation.unitPrice())));
        return client.post().uri("/api/v1/orders")
                .header("Idempotency-Key", reservation.orderKey()).bodyValue(request).retrieve()
                .bodyToMono(new ParameterizedTypeReference<ApiResponse<OrderResult>>() { })
                .switchIfEmpty(Mono.error(new IllegalStateException("Empty order response")))
                .map(response -> {
                    if (!response.isSuccess() || response.getData() == null || response.getData().id() <= 0) {
                        throw new IllegalStateException("Invalid order response");
                    }
                    return response.getData();
                }).timeout(Duration.ofSeconds(10));
    }

    private record OrderRequest(long accountId, long shippingFee, List<Item> items) { }
    private record Item(String productId, int quantity, long unitPrice) { }
}
