package com.miniecommerce.debcred.config;

import com.miniecommerce.debcred.adapter.outbound.persistence.jdbc.BalanceUpdateEntryJdbcRepository;
import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.BalanceUpdateEntryJpaRepository;
import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.mapper.BalanceUpdateJpaMapper;
import com.miniecommerce.debcred.adapter.outbound.persistence.strategy.EntityManagerEntrySaveStrategy;
import com.miniecommerce.debcred.adapter.outbound.persistence.strategy.EntrySaveStrategy;
import com.miniecommerce.debcred.adapter.outbound.persistence.strategy.JdbcEntrySaveStrategy;
import com.miniecommerce.debcred.adapter.outbound.persistence.strategy.JpaEntrySaveStrategy;
import com.miniecommerce.debcred.domain.BalanceUpdateEntry;
import jakarta.persistence.EntityManager;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Binds the generic save strategies to balance update entries.
 */
@Configuration
public class EntrySaveStrategyConfiguration {

    @Bean("jpaEntrySaveStrategy")
    EntrySaveStrategy<Long, BalanceUpdateEntry> jpaEntrySaveStrategy(BalanceUpdateEntryJpaRepository repository,
                                                                     BalanceUpdateJpaMapper mapper) {
        return new JpaEntrySaveStrategy<Long, BalanceUpdateEntry>(repository, mapper::toEntity);
    }

    @Bean("jdbcEntrySaveStrategy")
    EntrySaveStrategy<Long, BalanceUpdateEntry> jdbcEntrySaveStrategy(BalanceUpdateEntryJdbcRepository jdbcRepository) {
        return new JdbcEntrySaveStrategy<Long, BalanceUpdateEntry>(jdbcRepository::insertImportedEntries);
    }

    @Bean("entityManagerEntrySaveStrategy")
    EntrySaveStrategy<Long, BalanceUpdateEntry> entityManagerEntrySaveStrategy(EntityManager entityManager,
                                                                               BalanceUpdateJpaMapper mapper) {
        return new EntityManagerEntrySaveStrategy<Long, BalanceUpdateEntry>(entityManager, mapper::toEntity);
    }
}
