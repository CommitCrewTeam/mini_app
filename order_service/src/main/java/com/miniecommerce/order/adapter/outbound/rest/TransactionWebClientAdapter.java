package com.miniecommerce.order.adapter.outbound.rest;
import com.miniecommerce.order.app.port.outbound.TransactionPort;
import com.miniecommerce.common.payment.*;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import java.time.Duration;
@Component
public class TransactionWebClientAdapter implements TransactionPort {
    private final WebClient client;
    public TransactionWebClientAdapter(WebClient.Builder builder,@Value("${app.transaction.url}") String url) {client=builder.baseUrl(url).build();}
    public Mono<PaymentView> submit(PaymentCommand command) {
        return client.post().uri("/internal/v1/transactions").bodyValue(command).retrieve()
            .bodyToMono(PaymentView.class).timeout(Duration.ofSeconds(5))
            .switchIfEmpty(Mono.error(new IllegalStateException("Empty transaction response")));
    }
    public Mono<PaymentView> find(String id) {
        return client.get().uri("/internal/v1/transactions/{id}",id).retrieve()
            .bodyToMono(PaymentView.class).timeout(Duration.ofSeconds(5));
    }
}
