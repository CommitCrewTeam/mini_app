package com.miniecommerce.flashsale.adapter.inbound.rest;

import com.miniecommerce.common.response.GlobalExceptionHandler;
import com.miniecommerce.flashsale.app.command.BuyFlashSaleCommand;
import com.miniecommerce.flashsale.app.port.inbound.FlashSaleUseCase;
import com.miniecommerce.flashsale.domain.Reservation;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class FlashSaleControllerTest {
    private final FlashSaleUseCase useCase = mock(FlashSaleUseCase.class);
    private final UUID campaignId = UUID.randomUUID();
    private WebTestClient client;

    @BeforeEach
    void setUp() {
        client = WebTestClient.bindToController(new FlashSaleController(useCase))
                .controllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void purchaseReturnsDurablePendingResultAndDoesNotAcceptClientPrice() {
        var reservation = new Reservation(UUID.randomUUID(), campaignId, 7, "buy", 1, 1, 500,
                Reservation.Status.PROCESSING, null, Instant.now().plusSeconds(300), "Order outcome unknown");
        when(useCase.buy(any())).thenReturn(Mono.just(reservation));
        client.post().uri("/api/v1/flash-sales/{id}/purchases", campaignId)
                .header("Idempotency-Key", "buy").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"accountId\":7,\"quantity\":1,\"unitPrice\":1}")
                .exchange().expectStatus().isAccepted()
                .expectBody().jsonPath("$.data.unitPrice").isEqualTo(500)
                .jsonPath("$.data.status").isEqualTo("PROCESSING");
        verify(useCase).buy(new BuyFlashSaleCommand(campaignId, 7, 1, "buy"));
    }

    @Test
    void purchaseRequiresIdempotencyKey() {
        client.post().uri("/api/v1/flash-sales/{id}/purchases", campaignId)
                .contentType(MediaType.APPLICATION_JSON).bodyValue("{\"accountId\":7,\"quantity\":1}")
                .exchange().expectStatus().isBadRequest();
        verifyNoInteractions(useCase);
    }

    @Test
    void invalidQuantityIsRejectedAtBoundary() {
        client.post().uri("/api/v1/flash-sales/{id}/purchases", campaignId)
                .header("Idempotency-Key", "buy").contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{\"accountId\":7,\"quantity\":0}")
                .exchange().expectStatus().isBadRequest();
        verifyNoInteractions(useCase);
    }
}
