package com.miniecommerce.common.saga;

/**
 * How an injected saga failure should manifest.
 */
public enum SagaFailMode {
    /**
     * Fail locally without an async reply, letting the upstream saga time out.
     */
    TIMEOUT,
    /**
     * Publish an async error reply; application exceptions without a reply lead to saga timeout.
     */
    MESSAGE_ERROR
}
