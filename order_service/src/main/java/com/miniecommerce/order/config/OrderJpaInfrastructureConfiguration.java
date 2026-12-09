package com.miniecommerce.order.config;

import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;

/**
 * The service is reactive-first (R2DBC); JPA serves only the blocking batch write side.
 * Scanning is therefore restricted to the dedicated {@code jpa} adapter package so the
 * reactive repositories under {@code r2dbc} keep binding to R2DBC.
 */
@Configuration
@EntityScan("com.miniecommerce.order.adapter.outbound.persistence.jpa.entity")
@EnableJpaRepositories(
        basePackages = "com.miniecommerce.order.adapter.outbound.persistence.jpa",
        transactionManagerRef = "transactionManager")
public class OrderJpaInfrastructureConfiguration {
}
