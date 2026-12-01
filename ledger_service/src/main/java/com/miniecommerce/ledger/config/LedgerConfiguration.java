package com.miniecommerce.ledger.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.reactive.TransactionalOperator;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class LedgerConfiguration {
    @Bean
    TransactionalOperator ledgerTransactions(ReactiveTransactionManager manager) {
        return TransactionalOperator.create(manager);
    }
    @Bean
    DefaultErrorHandler ledgerErrorHandler() {
        DefaultErrorHandler handler = new DefaultErrorHandler(new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.setClassifications(java.util.Map.of(), true);
        return handler;
    }
}
