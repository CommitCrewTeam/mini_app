package com.miniecommerce.common.transaction;

import java.util.function.Supplier;

/**
 * Explicit transaction boundaries for orchestration code such as batch jobs.
 *
 * <p>Do not put remote calls, file I/O or other blocking work inside {@link #required} or
 * {@link #requiresNew}; wrap only the short database write itself.
 */
public interface TransactionRunner {

    <T> T required(Supplier<T> work);

    void required(Runnable work);

    <T> T requiresNew(Supplier<T> work);

    void requiresNew(Runnable work);

    <T> T readOnly(Supplier<T> work);

    /** Runs the work with any current transaction suspended. */
    <T> T outsideTransaction(Supplier<T> work);

    void outsideTransaction(Runnable work);
}
