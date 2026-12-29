package com.miniecommerce.flashsale.adapter.outbound.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.flashsale.domain.Reservation;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import static org.junit.jupiter.api.Assertions.*;

class FlashSaleOrderAdapterTest {
    @Test
    void sendsSnapshotAndStableKeyAndReadsExistingOrderResponseShape() throws Exception {
        var requestKey = new AtomicReference<String>();
        var requestBody = new AtomicReference<String>();
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/v1/orders", exchange -> {
            requestKey.set(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] response = """
                    {"success":true,"code":"200","data":{"id":42,"customerId":7,
                    "items":[{"productId":"9","quantity":2,"unitPrice":1000}],"shippingFee":0,
                    "totalAmount":2000,"status":"PAYMENT_PROCESSING","saga_step_fail":[],"error":null}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
        try {
            var adapter = new FlashSaleOrderAdapter(WebClient.builder(), "http://127.0.0.1:" + server.getAddress().getPort());
            var reservation = new Reservation(UUID.randomUUID(), UUID.randomUUID(), 7, "buy", 9, 2, 1000,
                    Reservation.Status.PROCESSING, null, Instant.now(), null);
            var result = adapter.placeOrResume(reservation).block();
            assertEquals(42, result.id());
            assertEquals("PAYMENT_PROCESSING", result.status());
            assertEquals(reservation.orderKey(), requestKey.get());
            var body = new ObjectMapper().readTree(requestBody.get());
            assertEquals(1000, body.at("/items/0/unitPrice").asLong());
            assertEquals(2, body.at("/items/0/quantity").asInt());
            assertEquals(7, body.path("accountId").asLong());
            assertEquals(0, body.path("shippingFee").asLong());
        } finally {
            server.stop(0);
        }
    }
}
