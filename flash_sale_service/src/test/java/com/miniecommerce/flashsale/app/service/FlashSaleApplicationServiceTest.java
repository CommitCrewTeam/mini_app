package com.miniecommerce.flashsale.app.service;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.flashsale.app.command.BuyFlashSaleCommand;
import com.miniecommerce.flashsale.app.port.outbound.FlashSaleOrderPort;
import com.miniecommerce.flashsale.app.port.outbound.FlashSaleRepositoryPort;
import com.miniecommerce.flashsale.domain.Campaign;
import com.miniecommerce.flashsale.domain.Reservation;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class FlashSaleApplicationServiceTest {
    private final FlashSaleRepositoryPort repository = mock(FlashSaleRepositoryPort.class);
    private final FlashSaleOrderPort orders = mock(FlashSaleOrderPort.class);
    private final TransactionalOperator transactions = mock(TransactionalOperator.class);
    private final Instant now = Instant.now();
    private final Campaign campaign = new Campaign(UUID.randomUUID(), 1, 500, 100, 2,
            now.minusSeconds(60), now.plusSeconds(60));
    private final Reservation processing = new Reservation(UUID.randomUUID(), campaign.id(), 7, "request", 1, 1,
            500, Reservation.Status.PROCESSING, null, now.plusSeconds(300), null);
    private FlashSaleApplicationService service;

    @BeforeEach
    void setUp() {
        when(transactions.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
        service = new FlashSaleApplicationService(repository, orders, transactions, Duration.ofMinutes(5));
        when(repository.campaign(campaign.id(), true)).thenReturn(Mono.just(campaign));
        when(repository.findByKey(7, "request")).thenReturn(Mono.just(processing));
    }

    @Test
    void timeoutPreservesReservationAndRecoveryUsesSameOrderKey() {
        when(repository.begin(processing.id())).thenReturn(Mono.just(processing));
        when(repository.find(processing.id())).thenReturn(Mono.just(processing));
        when(repository.retryLater(eq(processing.id()), anyString())).thenReturn(Mono.empty());
        when(orders.placeOrResume(processing)).thenReturn(Mono.error(new IllegalStateException("timeout")));
        StepVerifier.create(service.buy(new BuyFlashSaleCommand(campaign.id(), 7, 1, "request")))
                .expectNext(processing).verifyComplete();

        when(repository.due(50)).thenReturn(Flux.just(processing.id()));
        when(orders.placeOrResume(processing)).thenReturn(Mono.just(new FlashSaleOrderPort.OrderResult(42, "SHIPPED")));
        when(repository.recordOrder(processing.id(), 42, "SHIPPED")).thenReturn(Mono.empty());
        StepVerifier.create(service.recover()).verifyComplete();
        verify(orders, times(2)).placeOrResume(processing);
        verify(repository).recordOrder(processing.id(), 42, "SHIPPED");
        assertEquals("flash:" + processing.id(), processing.orderKey());
        verify(repository, never()).insert(any());
    }

    @Test
    void replayWithDifferentQuantityConflictsBeforeAnyRemoteCall() {
        StepVerifier.create(service.buy(new BuyFlashSaleCommand(campaign.id(), 7, 2, "request")))
                .expectError(AppException.class).verify();
        verifyNoInteractions(orders);
    }

    @Test
    void expiredHoldDoesNotCreateAnOrder() {
        Reservation released = new Reservation(processing.id(), campaign.id(), 7, "request", 1, 1, 500,
                Reservation.Status.RELEASED, null, now.minusSeconds(1), null);
        when(repository.begin(processing.id())).thenReturn(Mono.just(released));
        StepVerifier.create(service.buy(new BuyFlashSaleCommand(campaign.id(), 7, 1, "request")))
                .expectNext(released).verifyComplete();
        verifyNoInteractions(orders);
    }

    @Test
    void terminalReplayDoesNotRestartCheckout() {
        Reservation committed = new Reservation(processing.id(), campaign.id(), 7, "request", 1, 1, 500,
                Reservation.Status.COMMITTED, 42L, now, null);
        when(repository.findByKey(7, "request")).thenReturn(Mono.just(committed));
        StepVerifier.create(service.buy(new BuyFlashSaleCommand(campaign.id(), 7, 1, "request")))
                .expectNext(committed).verifyComplete();
        verifyNoInteractions(orders);
    }
}
