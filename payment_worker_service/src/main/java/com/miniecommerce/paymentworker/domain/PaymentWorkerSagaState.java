package com.miniecommerce.paymentworker.domain;

/**
 * The worker saga states carried on the wire in {@code paymentWorkerSagaState}.
 *
 * <p>The worker emits this small, self-explaining vocabulary instead of its internal
 * {@code PaymentStatus} enum, which additionally mixes transaction-service response states
 * (HOLD_PENDING, HELD, POST_PENDING, RELEASE_PENDING) and deprecated legacy values.
 * Consumers treat the field as an opaque value for tracing and error text.
 */
public enum PaymentWorkerSagaState {
    /**
     * Hold requested on the transaction service; the worker retries until it is confirmed.
     */
    HOLDING,
    /**
     * Hold confirmed; waiting for the partner authorization callback.
     */
    AUTHORIZING,
    /**
     * Partner authorized the payment; capture is requested next.
     */
    AUTHORIZED,
    /**
     * Capture requested on the partner; waiting for its callback.
     */
    CAPTURING,
    /**
     * Partner captured the payment; ledger posting comes next.
     */
    CAPTURED,
    /**
     * Ledger posting requested on the transaction service; not yet confirmed.
     */
    POSTING,
    /**
     * Money posted; the saga finished successfully.
     */
    SUCCEEDED,
    /**
     * Partner declined or capture failed; the hold is being released.
     */
    REVERSING,
    /**
     * Hold released; the saga finished with the payment undone.
     */
    REVERSED,
    /**
     * The saga failed before or without any money movement.
     */
    FAILED
}
