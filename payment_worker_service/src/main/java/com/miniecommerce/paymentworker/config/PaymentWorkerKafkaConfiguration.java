package com.miniecommerce.paymentworker.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class PaymentWorkerKafkaConfiguration {
    private static final int PARTITIONS = 3;

    @Bean
    public NewTopic workerCommandTopic(
            @Value("${app.kafka.topics.worker-command:payment_order.execute_order.command.payment_worker}")
            String topic) {
        return TopicBuilder.name(topic).partitions(PARTITIONS).replicas(1).build();
    }

    @Bean
    public NewTopic workerReplyTopic(
            @Value("${app.kafka.topics.worker-reply:payment_worker.execute_order.reply.payment_order}") String topic) {
        return TopicBuilder.name(topic).partitions(PARTITIONS).replicas(1).build();
    }
}
