package com.miniecommerce.common.transaction;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigureAfter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnSingleCandidate;
import org.springframework.boot.autoconfigure.jdbc.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Configuration;

import javax.sql.DataSource;

@AutoConfiguration
@AutoConfigureAfter({DataSourceTransactionManagerAutoConfiguration.class, HibernateJpaAutoConfiguration.class})
@ConditionalOnClass(PlatformTransactionManager.class)
public class TransactionRunnerAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnSingleCandidate(PlatformTransactionManager.class)
    TransactionRunner transactionRunner(PlatformTransactionManager transactionManager,
                                        ObjectProvider<TransactionNameBinder> binders) {
        return new SpringTransactionRunner(transactionManager, binders.getIfAvailable(() -> name -> {
        }));
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(name = "org.springframework.jdbc.datasource.ConnectionHolder")
    @ConditionalOnSingleCandidate(DataSource.class)
    static class JdbcNamingConfiguration {
        @Bean
        @ConditionalOnMissingBean(TransactionNameBinder.class)
        TransactionNameBinder transactionNameBinder(DataSource dataSource) {
            return new PostgresTransactionNameBinder(dataSource);
        }
    }
}
