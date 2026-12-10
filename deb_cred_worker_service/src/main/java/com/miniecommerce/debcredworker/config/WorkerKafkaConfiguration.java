package com.miniecommerce.debcredworker.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

/**
 * Bounded retry for transient auth/network failures. After the retries are exhausted the record is
 * logged and the offset advances; a poison record must not block a partition forever.
 */
@Configuration
public class WorkerKafkaConfiguration {

    @Bean
    public DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(1000L, 20L));
    }
}
