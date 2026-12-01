package com.miniecommerce.order.adapter.outbound.rest;
import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.outbound.rest.dto.PaymentMethodDto;
import com.miniecommerce.order.app.port.outbound.PaymentMethodPort;
import com.miniecommerce.order.domain.PaymentOption;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.core.ParameterizedTypeReference;
import reactor.core.publisher.Mono;
import java.util.List;
@Component
public class PaymentWebClientAdapter implements PaymentMethodPort {
    private final WebClient client;
    public PaymentWebClientAdapter(WebClient.Builder builder,@Value("${app.payment.url}") String url) { client=builder.baseUrl(url).build(); }
    public Mono<List<PaymentOption>> findActive() {
        return client.get().uri("/api/v1/payment-methods").retrieve()
            .bodyToMono(new ParameterizedTypeReference<ApiResponse<List<PaymentMethodDto>>>() {})
            .timeout(java.time.Duration.ofSeconds(5)).map(response -> response.getData()==null ? List.of() :
                response.getData().stream().filter(PaymentMethodDto::active)
                    .map(dto -> new PaymentOption(dto.code(),dto.name())).toList());
    }
}
