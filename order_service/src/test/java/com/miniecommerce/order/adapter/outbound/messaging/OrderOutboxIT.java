package com.miniecommerce.order.adapter.outbound.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.order.adapter.outbound.persistence.*;
import com.miniecommerce.order.adapter.outbound.persistence.mapper.OrderPersistenceMapper;
import com.miniecommerce.order.app.command.CreateOrderCommand;
import com.miniecommerce.order.app.service.PlaceOrderApplicationService;
import com.miniecommerce.order.domain.PlaceOrderDomainService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.*;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.*;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@DataJpaTest(properties = {"spring.jpa.hibernate.ddl-auto=validate", "app.kafka.topics.order-placed=order.placed"})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ContextConfiguration(classes = OrderOutboxIT.Config.class)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Testcontainers
class OrderOutboxIT {
    @Container static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Configuration
    @EntityScan(basePackageClasses = OrderEntity.class)
    @EnableJpaRepositories(basePackageClasses = OrderJpaRepository.class)
    @Import({OrderPersistenceAdapter.class, OrderPersistenceMapper.class, PlaceOrderApplicationService.class,
            PlaceOrderDomainService.class, OrderOutboxAdapter.class})
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper().findAndRegisterModules(); }
    }

    @Autowired PlaceOrderApplicationService orders;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager manager;
    @SuppressWarnings("unchecked") KafkaTemplate<String,String> kafka = mock(KafkaTemplate.class);
    CreateOrderCommand command = new CreateOrderCommand("customer", 0, List.of(new CreateOrderCommand.Item("1", 2, 100)));

    @BeforeEach void clean() {
        jdbc.update("DELETE FROM order_outbox");
        jdbc.update("DELETE FROM order_items");
        jdbc.update("DELETE FROM orders");
    }
    int count(String table) { return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class); }

    @Test void orderAndBothMessagesCommitWithoutKafka() {
        orders.placeOrder(command);
        assertEquals(1, count("orders"));
        assertEquals(2, count("order_outbox"));
        verifyNoInteractions(kafka);
    }

    @Test void businessRollbackLeavesNeitherOrderNorOutbox() {
        assertThrows(IllegalStateException.class, () -> new TransactionTemplate(manager).executeWithoutResult(status -> {
            orders.placeOrder(command);
            throw new IllegalStateException("crash before commit");
        }));
        assertEquals(0, count("orders"));
        assertEquals(0, count("order_outbox"));
    }

    @Test void invalidInventoryIdRollsBackOrder() {
        var invalid = new CreateOrderCommand("customer", 0, List.of(new CreateOrderCommand.Item("p-1", 2, 100)));
        assertThrows(com.miniecommerce.common.exception.AppException.class, () -> orders.placeOrder(invalid));
        assertEquals(0, count("orders"));
        assertEquals(0, count("order_outbox"));
    }

    @Test void concurrentRelaysSkipClaimedRows() throws Exception {
        orders.placeOrder(command);
        var entered = new java.util.concurrent.CountDownLatch(1);
        var release = new java.util.concurrent.CountDownLatch(1);
        var first = new java.util.concurrent.atomic.AtomicBoolean(true);
        when(kafka.send(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            if (first.compareAndSet(true, false)) {
                entered.countDown();
                assertTrue(release.await(10, java.util.concurrent.TimeUnit.SECONDS));
            }
            return CompletableFuture.completedFuture(null);
        });
        var relay = new OrderOutboxPublisher(jdbc, kafka, manager);
        var worker = CompletableFuture.runAsync(relay::publishPending);
        try {
            assertTrue(entered.await(10, java.util.concurrent.TimeUnit.SECONDS));
            relay.publishPending();
            assertEquals(1, jdbc.queryForObject("SELECT count(*) FROM order_outbox WHERE published_at IS NOT NULL", Integer.class));
        } finally {
            release.countDown();
        }
        worker.get(10, java.util.concurrent.TimeUnit.SECONDS);
        verify(kafka, times(2)).send(anyString(), anyString(), anyString());
    }

    @Test void outboxInsertFailureAlsoRollsBackOrder() {
        jdbc.execute("ALTER TABLE order_outbox ADD CONSTRAINT injected_failure CHECK (topic <> 'inventory.commands')");
        try {
            assertThrows(RuntimeException.class, () -> orders.placeOrder(command));
            assertEquals(0, count("orders"));
            assertEquals(0, count("order_outbox"));
        } finally {
            jdbc.execute("ALTER TABLE order_outbox DROP CONSTRAINT injected_failure");
        }
    }

    @Test void failedAckRetriesIdenticalPayloadAndMarksPublishedOnlyAfterSuccess() {
        orders.placeOrder(command);
        var payloads = jdbc.queryForList("SELECT payload FROM order_outbox ORDER BY id", String.class);
        when(kafka.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker down")));
        var relay = new OrderOutboxPublisher(jdbc, kafka, manager);
        relay.publishPending();
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM order_outbox WHERE published_at IS NULL AND attempts=1", Integer.class));
        jdbc.update("UPDATE order_outbox SET next_attempt_at=CURRENT_TIMESTAMP");
        when(kafka.send(anyString(), anyString(), anyString())).thenReturn(CompletableFuture.completedFuture(null));
        relay.publishPending();
        assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM order_outbox WHERE published_at IS NOT NULL", Integer.class));
        for (String payload : payloads) verify(kafka, times(2)).send(anyString(), anyString(), eq(payload));
    }

    @Test void crashAfterAckBeforeMarkingPublishedReplaysSameMessage() {
        orders.placeOrder(command);
        jdbc.execute("ALTER TABLE order_outbox ADD CONSTRAINT injected_failure CHECK (published_at IS NULL)");
        when(kafka.send(anyString(), anyString(), anyString())).thenReturn(CompletableFuture.completedFuture(null));
        var relay = new OrderOutboxPublisher(jdbc, kafka, manager);
        try {
            assertThrows(RuntimeException.class, relay::publishPending);
            assertEquals(2, jdbc.queryForObject("SELECT count(*) FROM order_outbox WHERE published_at IS NULL", Integer.class));
        } finally {
            jdbc.execute("ALTER TABLE order_outbox DROP CONSTRAINT injected_failure");
        }
        relay.publishPending();
        verify(kafka, times(3)).send(anyString(), anyString(), anyString());
    }
}
