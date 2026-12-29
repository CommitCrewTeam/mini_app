package com.miniecommerce.flashsale;

import com.miniecommerce.flashsale.app.port.outbound.FlashSaleOrderPort;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Mono;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Boots the actual HTTP server, dependency wiring and Liquibase against PostgreSQL. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "app.flash-sale.recovery-enabled=false")
@Testcontainers(disabledWithoutDocker = true)
class FlashSaleApplicationTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.r2dbc.url", () -> "r2dbc:postgresql://" + postgres.getHost() + ":"
                + postgres.getMappedPort(5432) + "/" + postgres.getDatabaseName());
        properties.add("spring.r2dbc.username", postgres::getUsername);
        properties.add("spring.r2dbc.password", postgres::getPassword);
        properties.add("spring.liquibase.url", postgres::getJdbcUrl);
        properties.add("spring.liquibase.user", postgres::getUsername);
        properties.add("spring.liquibase.password", postgres::getPassword);
    }

    @Autowired WebTestClient client;
    @MockBean FlashSaleOrderPort orders;

    @Test
    void migratedApplicationAcceptsPurchaseAndReplaysItsCommittedResult() {
        when(orders.placeOrResume(any())).thenReturn(Mono.just(new FlashSaleOrderPort.OrderResult(42, "SHIPPED")));
        var created = client.post().uri("/api/v1/flash-sales").bodyValue(Map.of(
                        "phoneId", 1, "unitPrice", 1000, "quota", 100, "perCustomerLimit", 2,
                        "startsAt", Instant.now().minusSeconds(60), "endsAt", Instant.now().plusSeconds(3600)))
                .exchange().expectStatus().isCreated().expectBody(com.fasterxml.jackson.databind.JsonNode.class)
                .returnResult().getResponseBody();
        UUID campaign = UUID.fromString(created.path("data").path("id").asText());
        for (int attempt = 0; attempt < 2; attempt++) {
            client.post().uri("/api/v1/flash-sales/{id}/purchases", campaign)
                    .header("Idempotency-Key", "checkout").bodyValue(Map.of("accountId", 7, "quantity", 1))
                    .exchange().expectStatus().isAccepted().expectBody()
                    .jsonPath("$.data.status").isEqualTo("COMMITTED")
                    .jsonPath("$.data.orderId").isEqualTo(42)
                    .jsonPath("$.data.unitPrice").isEqualTo(1000);
        }
        verify(orders, times(1)).placeOrResume(any());
    }
}
