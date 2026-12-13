package com.miniecommerce.common.saga;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.miniecommerce.common.domain.SagaStepFail;

/**
 * Matches saga failure requests carried by commands and reply payloads.
 */
public final class SagaFaults {
    private static final Logger log = LoggerFactory.getLogger(SagaFaults.class);
    private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();

    private SagaFaults() {
    }

    public static boolean matches(List<SagaStepFail> sagaStepFail, SagaStepFail step) {
        return sagaStepFail != null && step != null && sagaStepFail.contains(step);
    }

    static boolean matchesPayload(String payload, SagaStepFail step) {
        return matches(readSagaStepFail(payload), step);
    }

    private static List<SagaStepFail> readSagaStepFail(String payload) {
        if (payload == null || payload.isBlank()) {
            return List.of();
        }
        try {
            JsonNode root = MAPPER.readTree(payload);
            JsonNode node = root.get("saga_step_fail");
            if (node == null || node.isNull()) {
                node = root.get("sagaStepFail");
            }
            if (node == null || node.isNull() || !node.isArray()) {
                return List.of();
            }
            List<SagaStepFail> values = new java.util.ArrayList<>();
            for (JsonNode item : node) {
                if (item != null && item.isTextual()) {
                    try {
                        values.add(SagaStepFail.valueOf(item.asText().trim().toUpperCase()));
                    } catch (IllegalArgumentException ignored) {
                        // ignore unknown values
                    }
                }
            }
            return SagaStepFail.normalize(values);
        } catch (Exception e) {
            log.debug("Cannot read saga_step_fail from payload: {}", e.toString());
            return List.of();
        }
    }

}
