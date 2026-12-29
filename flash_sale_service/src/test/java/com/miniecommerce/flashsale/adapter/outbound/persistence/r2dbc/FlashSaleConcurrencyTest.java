package com.miniecommerce.flashsale.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.flashsale.app.command.BuyFlashSaleCommand;
import com.miniecommerce.flashsale.app.port.outbound.FlashSaleOrderPort;
import com.miniecommerce.flashsale.app.service.FlashSaleApplicationService;
import com.miniecommerce.flashsale.domain.Campaign;
import com.miniecommerce.flashsale.domain.Reservation;
import io.r2dbc.spi.ConnectionFactories;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import static org.junit.jupiter.api.Assertions.*;

/** Real PostgreSQL tests: row locks, unique constraints and statement snapshots cannot be mocked. */
@Testcontainers(disabledWithoutDocker = true)
class FlashSaleConcurrencyTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");
    private DatabaseClient database;
    private FlashSaleRepositoryAdapter repository;
    private FlashSaleApplicationService service;

    @BeforeEach
    void setUp() throws Exception {
        var factory = ConnectionFactories.get("r2dbc:postgresql://" + postgres.getUsername() + ":"
                + postgres.getPassword() + "@" + postgres.getHost() + ":" + postgres.getMappedPort(5432)
                + "/" + postgres.getDatabaseName());
        database = DatabaseClient.create(factory);
        database.sql("DROP TABLE IF EXISTS flash_reservation").fetch().rowsUpdated().block();
        database.sql("DROP TABLE IF EXISTS flash_campaign").fetch().rowsUpdated().block();
        try (var input = getClass().getResourceAsStream("/db/changelog/changes/001-flash-sale.sql")) {
            String schema = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            Flux.fromArray(schema.split(";"))
                    .filter(sql -> !sql.isBlank())
                    .concatMap(sql -> database.sql(sql).fetch().rowsUpdated()).then().block();
        }
        repository = new FlashSaleRepositoryAdapter(database);
        var ids = new ConcurrentHashMap<UUID, Long>();
        var sequence = new AtomicLong();
        FlashSaleOrderPort orders = reservation -> Mono.just(new FlashSaleOrderPort.OrderResult(
                ids.computeIfAbsent(reservation.id(), ignored -> sequence.incrementAndGet()), "PAYMENT_PROCESSING"));
        service = new FlashSaleApplicationService(repository, orders,
                TransactionalOperator.create(new R2dbcTransactionManager(factory)), Duration.ofMinutes(5));
    }

    @Test
    void concurrentBuyersCannotExceedQuota() {
        Campaign campaign = campaign(10, 2);
        Long accepted = Flux.range(1, 100).flatMap(customer ->
                service.buy(new BuyFlashSaleCommand(campaign.id(), customer, 1, "buy"))
                        .onErrorResume(AppException.class, error -> Mono.empty()), 20)
                .count().block(Duration.ofSeconds(30));
        assertEquals(10L, accepted);
        assertEquals(10L, repository.used(campaign.id(), null).block());
    }

    @Test
    void differentKeysCannotBypassCustomerLimit() {
        Campaign campaign = campaign(100, 2);
        Long accepted = Flux.range(1, 20).flatMap(request ->
                service.buy(new BuyFlashSaleCommand(campaign.id(), 7, 1, "buy-" + request))
                        .onErrorResume(AppException.class, error -> Mono.empty()), 10)
                .count().block(Duration.ofSeconds(30));
        assertEquals(2L, accepted);
        assertEquals(2L, repository.used(campaign.id(), 7L).block());
    }

    @Test
    void simultaneousSameKeyUsesOneReservationAndOneOrder() {
        Campaign campaign = campaign(100, 2);
        var reservations = Flux.range(1, 20).flatMap(ignored ->
                service.buy(new BuyFlashSaleCommand(campaign.id(), 7, 1, "same")), 10)
                .collectList().block(Duration.ofSeconds(30));
        assertEquals(1, reservations.stream().map(Reservation::id).distinct().count());
        assertEquals(1, reservations.stream().map(Reservation::orderId).distinct().count());
        assertEquals(1L, repository.used(campaign.id(), null).block());
    }

    @Test
    void expiredUnstartedHoldReleasesButDispatchedOrderCannotExpire() {
        Campaign campaign = campaign(10, 2);
        var held = new Reservation(UUID.randomUUID(), campaign.id(), 7, "expired", 1, 1, 500,
                Reservation.Status.HELD, null, Instant.now().minusSeconds(1), null);
        repository.insert(held).block();
        assertEquals(Reservation.Status.RELEASED, repository.begin(held.id()).block().status());
        assertEquals(0L, repository.used(campaign.id(), null).block());

        var processing = service.buy(new BuyFlashSaleCommand(campaign.id(), 7, 1, "started")).block();
        database.sql("UPDATE flash_reservation SET expires_at = clock_timestamp() - interval '1 second' WHERE id = :id")
                .bind("id", processing.id()).fetch().rowsUpdated().block();
        assertEquals(Reservation.Status.PROCESSING, repository.begin(processing.id()).block().status());
        assertEquals(1L, repository.used(campaign.id(), null).block());
    }

    @Test
    void lateInFlightResponseCannotOverwriteTerminalSettlement() {
        Campaign campaign = campaign(10, 2);
        var reservation = service.buy(new BuyFlashSaleCommand(campaign.id(), 7, 1, "settle")).block();
        repository.recordOrder(reservation.id(), reservation.orderId(), "SHIPPED").block();
        repository.recordOrder(reservation.id(), reservation.orderId(), "PENDING").block();
        repository.recordOrder(reservation.id(), reservation.orderId(), "CANCELLED").block();
        assertEquals(Reservation.Status.COMMITTED, repository.find(reservation.id()).block().status());
        assertEquals(1L, repository.used(campaign.id(), null).block());
    }

    private Campaign campaign(int quota, int customerLimit) {
        return repository.create(new Campaign(UUID.randomUUID(), 1, 500, quota, customerLimit,
                Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600))).block();
    }
}
