package com.miniecommerce.order.adapter.outbound.rest;
import com.miniecommerce.common.response.ApiResponse;
import com.miniecommerce.order.adapter.outbound.rest.dto.PhoneDto;
import com.miniecommerce.order.app.port.outbound.InventoryPort;
import com.miniecommerce.order.domain.InventoryItem;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.core.ParameterizedTypeReference;
import reactor.core.publisher.Mono;
import java.util.*;
@Component
public class InventoryWebClientAdapter implements InventoryPort {
    private final WebClient client;
    public InventoryWebClientAdapter(WebClient.Builder builder,@Value("${app.inventory.url}") String url) { client=builder.baseUrl(url).build(); }
    public Mono<List<InventoryItem>> getItemsForOrderPreview(List<String> ids) {
        if (ids.isEmpty()) return Mono.just(List.of());
        return client.get().uri(u -> u.path("/api/v1/phones/by-ids").queryParam("ids",String.join(",",ids)).build())
            .retrieve().bodyToMono(new ParameterizedTypeReference<ApiResponse<List<PhoneDto>>>() {})
            .timeout(java.time.Duration.ofSeconds(5)).map(response -> {
                Map<String,PhoneDto> phones=new HashMap<>();
                if(response.getData()!=null) response.getData().forEach(phone -> phones.put(phone.id().toString(),phone));
                return ids.stream().map(id -> {
                    var phone=phones.get(id);
                    return new InventoryItem(id,phone==null?null:phone.name(),phone==null?null:phone.detail(),
                        phone!=null && phone.active(),phone==null?0:phone.stock());
                }).toList();
            });
    }
}
