package com.miniecommerce.paymentexecutor.adapter.outbound.rest;
import com.miniecommerce.paymentexecutor.app.port.outbound.PartnerPort;
import com.miniecommerce.common.payment.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
@Component
public class PartnerWebClientAdapter implements PartnerPort {
 private final WebClient client;
 private final String mode;
 private final PaymentStatus stubResult;
 public PartnerWebClientAdapter(WebClient.Builder builder,
     @Value("${app.partner.url:http://localhost:6099}") String url,
     @Value("${app.partner.mode:remote}") String mode,
     @Value("${app.partner.stub-result:UNKNOWN}") PaymentStatus stubResult) {
  client=builder.baseUrl(url).build(); this.mode=mode; this.stubResult=stubResult;
 }
 public Mono<PaymentStatus> execute(PaymentCommand c) {
  if ("stub".equals(mode)) return Mono.just(stubResult);
  return client.post().uri("/payments").header("Idempotency-Key",c.orderId()).bodyValue(c)
    .retrieve().bodyToMono(PaymentView.class).map(PaymentView::status);
 }
 public Mono<PaymentStatus> find(String orderId) {
  if ("stub".equals(mode)) return Mono.just(stubResult);
  return client.get().uri("/payments/{id}",orderId).retrieve().bodyToMono(PaymentView.class).map(PaymentView::status);
 }
}
