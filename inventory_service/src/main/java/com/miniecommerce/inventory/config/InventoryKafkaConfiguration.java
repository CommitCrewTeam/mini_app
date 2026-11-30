package com.miniecommerce.inventory.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

@Configuration
public class InventoryKafkaConfiguration {
    @Bean
    public DefaultErrorHandler inventoryKafkaErrorHandler() {
        // Never silently recover/commit a failed command. Poison messages require operator intervention.
        var handler = new DefaultErrorHandler(new FixedBackOff(1000L, FixedBackOff.UNLIMITED_ATTEMPTS));
        handler.setClassifications(java.util.Map.of(Exception.class, true), true);
        handler.setAckAfterHandle(false);
        return handler;
    }
}
