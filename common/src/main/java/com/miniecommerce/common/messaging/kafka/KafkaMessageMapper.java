package com.miniecommerce.common.messaging.kafka;

import java.nio.charset.StandardCharsets;

import org.apache.kafka.clients.producer.ProducerRecord;
import org.mapstruct.Mapper;

/**
 * Single gateway from any KafkaMessage to the wire format.
 */
@Mapper
public interface KafkaMessageMapper {

    default ProducerRecord<String, String> toKafkaRecord(KafkaMessage message) {
        var record = new ProducerRecord<String, String>(message.topic(), message.key(), message.payload());
        record.headers().add("message_id", message.id().getBytes(StandardCharsets.UTF_8));
        return record;
    }
}
