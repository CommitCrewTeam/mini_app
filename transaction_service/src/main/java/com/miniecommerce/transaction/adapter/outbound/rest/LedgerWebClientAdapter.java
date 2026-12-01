package com.miniecommerce.transaction.adapter.outbound.rest;
import com.miniecommerce.transaction.app.port.outbound.LedgerPort;
import com.miniecommerce.common.payment.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import java.time.Duration;
@Component
public class LedgerWebClientAdapter implements LedgerPort {
 private final WebClient client;
 public LedgerWebClientAdapter(WebClient.Builder builder,
     @Value("${app.ledger.url:http://localhost:6016}") String url,
     @Value("${app.ledger.token:}") String token) {
  client=builder.baseUrl(url).defaultHeader("Authorization","Bearer " + token).build();
 }
 public Mono<LedgerReply> hold(PaymentCommand c) {
  return client.post().uri("/internal/v1/ledger/holds").header("Idempotency-Key",c.orderId()+":hold")
    .bodyValue(c).retrieve().bodyToMono(LedgerReply.class).timeout(Duration.ofSeconds(5))
    .switchIfEmpty(Mono.error(new IllegalStateException("Empty ledger response")));
 }
 public Mono<LedgerReply> post(String reference, String holdId) { return finish(reference,holdId,"post"); }
 public Mono<LedgerReply> release(String reference, String holdId) { return finish(reference,holdId,"release"); }
 private Mono<LedgerReply> finish(String reference,String holdId,String action) {
  return client.post().uri("/internal/v1/ledger/holds/{id}/{action}",holdId,action)
   .header("Idempotency-Key",reference+":"+action).retrieve().bodyToMono(LedgerReply.class)
   .timeout(Duration.ofSeconds(5)).switchIfEmpty(Mono.error(new IllegalStateException("Empty ledger response")));
 }
}
