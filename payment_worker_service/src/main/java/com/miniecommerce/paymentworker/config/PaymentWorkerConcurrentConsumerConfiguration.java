package com.miniecommerce.paymentworker.config;

import org.springframework.boot.autoconfigure.kafka.ConcurrentKafkaListenerContainerFactoryConfigurer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;

/**
 * Runs the worker command listener with three concurrent Kafka consumers.
 *
 * <p>The command topic has three partitions and messages are keyed by orderId, so each order is
 * still processed in order by exactly one of the three consumers. This is the
 * {@link ConcurrentKafkaListenerContainerFactory} based consumer pool (one listener container with
 * concurrency 3). Horizontal scaling is also safe because every instance joins the same group.
 */
@Configuration
public class PaymentWorkerConcurrentConsumerConfiguration {
    public static final int CONSUMER_COUNT = 3;

    @Bean(name = "paymentWorkerConcurrentKafkaListenerContainerFactory")
    public ConcurrentKafkaListenerContainerFactory<Object, Object>
    paymentWorkerConcurrentKafkaListenerContainerFactory(
            ConcurrentKafkaListenerContainerFactoryConfigurer configurer,
            ConsumerFactory<Object, Object> consumerFactory) {
        var factory = new ConcurrentKafkaListenerContainerFactory<>();
        configurer.configure(factory, consumerFactory);
        factory.setConcurrency(CONSUMER_COUNT);
        return factory;
    }
}
