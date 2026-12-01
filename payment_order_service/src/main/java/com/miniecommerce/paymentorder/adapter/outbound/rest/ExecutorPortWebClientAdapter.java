package com.miniecommerce.paymentorder.adapter.outbound.rest;
import com.miniecommerce.paymentorder.app.port.outbound.ExecutorPort;
import com.miniecommerce.common.payment.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import java.time.Duration;
@Component
public class ExecutorPortWebClientAdapter implements ExecutorPort {
 private final WebClient client;
 public ExecutorPortWebClientAdapter(WebClient.Builder builder, @Value("${app.executor.url:http://localhost:6015}") String url) { client=builder.baseUrl(url).build(); }
 public Mono<PaymentView> submit(PaymentCommand c) { return client.post().uri("/internal/v1/payment-attempts").bodyValue(c)
  .retrieve().bodyToMono(PaymentView.class).timeout(Duration.ofSeconds(5)).switchIfEmpty(Mono.error(new IllegalStateException("Empty payment response"))); }
 public Mono<PaymentView> find(String id) { return client.get().uri("/internal/v1/payment-attempts/{id}",id)
  .retrieve().bodyToMono(PaymentView.class).timeout(Duration.ofSeconds(5)).switchIfEmpty(Mono.error(new IllegalStateException("Empty payment response"))); }
}
