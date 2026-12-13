package com.miniecommerce.common.saga;

import com.fasterxml.jackson.databind.JsonNode;
import com.miniecommerce.common.domain.SagaStepFail;
import com.miniecommerce.common.exception.AppException;
import com.miniecommerce.common.exception.ErrorCode;

/**
 * Shared async error contract. data retains reply identifiers, version and domain fields.
 */
public record KafkaErrorMessage(String type,
        int version,
        String code,
        String message,
        SagaStepFail step,
        JsonNode data) {
    public static final String TYPE = "SAGA_ERROR";
    public static final int VERSION = 1;

    public static KafkaErrorMessage of(ErrorCode code, String message, SagaStepFail step, JsonNode data) {
        return new KafkaErrorMessage(TYPE, VERSION, code.name(), message, step, data);
    }

    /**
     * Explicit conversion only: unexpected application exceptions must still result in no reply.
     */
    public static KafkaErrorMessage from(AppException error, SagaStepFail step, JsonNode data) {
        return of(error.getErrorCode(), error.getMessage(), step, data);
    }
}
