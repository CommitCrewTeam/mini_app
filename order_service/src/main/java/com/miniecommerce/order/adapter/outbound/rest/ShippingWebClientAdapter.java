package com.miniecommerce.order.adapter.outbound.rest;
import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.outbound.rest.dto.ShippingMethodDto;
import com.miniecommerce.order.app.port.outbound.ShippingMethodPort;
import com.miniecommerce.order.domain.ShippingOption;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.core.ParameterizedTypeReference;
import reactor.core.publisher.Mono;
import java.util.List;
@Component
public class ShippingWebClientAdapter implements ShippingMethodPort {
    private final WebClient client;
    public ShippingWebClientAdapter(WebClient.Builder builder,@Value("${app.shipping.url}") String url) { client=builder.baseUrl(url).build(); }
    public Mono<List<ShippingOption>> findActive() {
        return client.get().uri("/api/v1/shipping-methods").retrieve()
            .bodyToMono(new ParameterizedTypeReference<ApiResponse<List<ShippingMethodDto>>>() {})
            .timeout(java.time.Duration.ofSeconds(5)).map(response -> response.getData()==null ? List.of() :
                response.getData().stream().filter(ShippingMethodDto::active)
                    .map(dto -> new ShippingOption(dto.code(),dto.name(), dto.baseFee() == null ? 0L : dto.baseFee().longValue())).toList());
    }
}
