package com.miniecommerce.common.anotation.flow;

/**
 * How a continuation is reached; independent of blocking versus reactive execution.
 */
public enum FlowTransport {
    LOCAL,
    HTTP,
    KAFKA,
    OUTBOX_KAFKA,
    SCHEDULED
}
