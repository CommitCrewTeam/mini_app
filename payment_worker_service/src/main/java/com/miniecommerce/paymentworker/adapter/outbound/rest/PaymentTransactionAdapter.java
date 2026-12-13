package com.miniecommerce.paymentworker.adapter.outbound.rest;

import com.miniecommerce.paymentworker.app.port.outbound.client.PaymentTransactionPort;
import com.miniecommerce.paymentworker.domain.PaymentWorkerPojo.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;

@Component
public class PaymentTransactionAdapter implements PaymentTransactionPort {
    private final WebClient client;

    public PaymentTransactionAdapter(WebClient.Builder builder,
                                     @Value("${app.transaction.url:http://localhost:6014}") String url) {
        client = builder.baseUrl(url).build();
    }

    public Mono<PaymentView> createTransaction(PaymentCommand command) {
        return response(client.post().uri("/internal/v1/transactions").bodyValue(command));
    }

    public Mono<PaymentView> findByOrderId(String id) {
        return response(client.get().uri("/internal/v1/transactions/{id}", id));
    }

    public Mono<PaymentView> requestPosting(String id) {
        return response(client.post().uri("/internal/v1/transactions/{id}/post", id));
    }

    public Mono<PaymentView> requestRelease(String id) {
        return response(client.post().uri("/internal/v1/transactions/{id}/release", id));
    }

    private Mono<PaymentView> response(WebClient.RequestHeadersSpec<?> request) {
        return request.retrieve().bodyToMono(PaymentView.class).timeout(Duration.ofSeconds(5))
                .switchIfEmpty(Mono.error(new IllegalStateException("Empty transaction response")));
    }
}
