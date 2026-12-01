package com.miniecommerce.transaction.adapter.outbound.rest;
import com.miniecommerce.transaction.app.port.outbound.PaymentOrderPort;
import com.miniecommerce.common.payment.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import java.time.Duration;
@Component
public class PaymentOrderPortWebClientAdapter implements PaymentOrderPort {
 private final WebClient client;
 public PaymentOrderPortWebClientAdapter(WebClient.Builder builder, @Value("${app.payment-order.url:http://localhost:6006}") String url) { client=builder.baseUrl(url).build(); }
 public Mono<PaymentView> submit(PaymentCommand c) { return client.post().uri("/internal/v1/payment-orders").bodyValue(c)
  .retrieve().bodyToMono(PaymentView.class).timeout(Duration.ofSeconds(5)).switchIfEmpty(Mono.error(new IllegalStateException("Empty payment response"))); }
 public Mono<PaymentView> find(String id) { return client.get().uri("/internal/v1/payment-orders/{id}",id)
  .retrieve().bodyToMono(PaymentView.class).timeout(Duration.ofSeconds(5)).switchIfEmpty(Mono.error(new IllegalStateException("Empty payment response"))); }
}
