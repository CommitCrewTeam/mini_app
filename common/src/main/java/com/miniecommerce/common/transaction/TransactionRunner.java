package com.miniecommerce.common.transaction;

import java.util.function.Supplier;

/**
 * Explicit transaction boundaries for orchestration code such as batch jobs.
 *
 * <p>Do not put remote calls, file I/O or other blocking work inside {@link #required} or
 * {@link #requiresNew}; wrap only the short database write itself.
 *
 * <p>The {@code name} overloads tag the transaction so it can be identified in logs and through
 * {@link org.springframework.transaction.support.TransactionSynchronizationManager}. Names should
 * be stable, readable identifiers such as {@code "debcred:import:save-entries"}.
 */
public interface TransactionRunner {

    <T> T required(Supplier<T> work);

    void required(Runnable work);

    <T> T required(String name, Supplier<T> work);

    void required(String name, Runnable work);

    <T> T requiresNew(Supplier<T> work);

    void requiresNew(Runnable work);

    <T> T requiresNew(String name, Supplier<T> work);

    void requiresNew(String name, Runnable work);

    <T> T readOnly(Supplier<T> work);

    <T> T readOnly(String name, Supplier<T> work);

    /** Runs the work with any current transaction suspended. */
    <T> T outsideTransaction(Supplier<T> work);

    void outsideTransaction(Runnable work);

    /** Runs the work with any current transaction suspended. */
    <T> T outsideTransaction(String name, Supplier<T> work);

    void outsideTransaction(String name, Runnable work);
}
