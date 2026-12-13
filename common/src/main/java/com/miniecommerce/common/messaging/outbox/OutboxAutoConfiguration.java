package com.miniecommerce.common.messaging.outbox;

import com.miniecommerce.common.messaging.kafka.KafkaMessageMapper;
import com.miniecommerce.common.messaging.kafka.KafkaMessageMapperImpl;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.reactive.TransactionalOperator;

@AutoConfiguration
@ConditionalOnClass(KafkaTemplate.class)
public class OutboxAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean
    KafkaMessageMapper kafkaMessageMapper() {
        return new KafkaMessageMapperImpl();
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(OutboxRelayPort.class)
    OutboxRelay outboxRelay(OutboxRelayPort outbox, KafkaTemplate<String, String> kafka,
                            KafkaMessageMapper mapper, TransactionalOperator tx) {
        return new OutboxRelay(outbox, kafka, mapper, tx);
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnBean(BlockingOutboxPort.class)
    BlockingOutboxRelay blockingOutboxRelay(BlockingOutboxPort outbox,
                                            KafkaTemplate<String, String> kafka, KafkaMessageMapper mapper) {
        return new BlockingOutboxRelay(outbox, kafka, mapper);
    }
}
