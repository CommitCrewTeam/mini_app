package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.mapper.OrderPersistenceMapper;
import com.miniecommerce.order.domain.MoneyValue;
import com.miniecommerce.order.domain.OrderAggregateRoot;
import io.r2dbc.spi.ConnectionFactories;
import java.sql.DriverManager;
import java.time.Duration;
import liquibase.Contexts;
import liquibase.Liquibase;
import liquibase.database.jvm.JdbcConnection;
import liquibase.resource.ClassLoaderResourceAccessor;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.data.r2dbc.core.R2dbcEntityTemplate;
import org.springframework.data.r2dbc.repository.support.R2dbcRepositoryFactory;
import org.springframework.r2dbc.connection.R2dbcTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import static org.junit.jupiter.api.Assertions.*;

@Testcontainers(disabledWithoutDocker = true)
class OrderIdempotencyTest {
    @Container
    static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Test
    void concurrentInsertsKeepTransactionUsableAndPersistOneOrderWithOneItem() throws Exception {
        try (var connection = DriverManager.getConnection(postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
             var liquibase = new Liquibase("db/changelog/db.changelog-master.yaml",
                     new ClassLoaderResourceAccessor(), new JdbcConnection(connection))) {
            liquibase.update(new Contexts());
        }
        var connections = ConnectionFactories.get("r2dbc:postgresql://" + postgres.getUsername() + ":"
                + postgres.getPassword() + "@" + postgres.getHost() + ":" + postgres.getMappedPort(5432)
                + "/" + postgres.getDatabaseName());
        var template = new R2dbcEntityTemplate(connections);
        var factory = new R2dbcRepositoryFactory(template);
        var adapter = new OrderPersistenceAdapter(factory.getRepository(OrderReactiveRepository.class),
                factory.getRepository(OrderItemReactiveRepository.class),
                Mappers.getMapper(OrderPersistenceMapper.class), template);
        var transactions = TransactionalOperator.create(new R2dbcTransactionManager(connections));
        var results = Flux.range(1, 20).flatMap(ignored -> Mono.defer(() -> {
            var order = OrderAggregateRoot.create(7L, MoneyValue.ZERO);
            order.addItem("1", 1, MoneyValue.of(500));
            return adapter.save(order, "flash:concurrent-key").as(transactions::transactional);
        }), 10).collectList().block(Duration.ofSeconds(30));

        assertEquals(20, results.size());
        assertEquals(1, results.stream().map(OrderAggregateRoot::getId).distinct().count());
        assertTrue(results.stream().allMatch(order -> order.getItems().size() == 1));
        assertEquals(1L, template.getDatabaseClient().sql("SELECT COUNT(*) FROM orders")
                .map((row, metadata) -> row.get(0, Long.class)).one().block());
        assertEquals(1L, template.getDatabaseClient().sql("SELECT COUNT(*) FROM order_items")
                .map((row, metadata) -> row.get(0, Long.class)).one().block());
    }
}
