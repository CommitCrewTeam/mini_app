package com.miniecommerce.common.saga;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Decodes ordinary replies and the shared error envelope without changing domain DTOs.
 */
public final class KafkaReplyMessages {
    private KafkaReplyMessages() {
    }

    public static <T> T readValue(ObjectMapper mapper, String payload, Class<T> replyType)
            throws JsonProcessingException {
        var root = mapper.readTree(payload);
        if (root != null && KafkaErrorMessage.TYPE.equals(root.path("type").asText())) {
            KafkaErrorMessage error = mapper.treeToValue(root, KafkaErrorMessage.class);
            if (error.version() != KafkaErrorMessage.VERSION || error.code() == null
                    || error.message() == null || error.step() == null
                    || error.data() == null || !error.data().isObject()) {
                throw new IllegalArgumentException("Invalid or unsupported Kafka error message");
            }
            return mapper.treeToValue(error.data(), replyType);
        }
        return mapper.treeToValue(root, replyType);
    }
}
