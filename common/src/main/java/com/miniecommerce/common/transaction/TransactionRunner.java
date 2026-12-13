package com.miniecommerce.common.transaction;

import java.util.function.Supplier;

/**
 * Explicit transaction boundaries for orchestration code such as batch jobs.
 *
 * <p>Do not put remote calls, file I/O or other blocking work inside {@link #required} or
 * {@link #requiresNew}; wrap only the short database write itself.
 *
 * <p>The {@code name} overloads tag the transaction so it can be identified in logs and through
 * {@link org.springframework.transaction.support.TransactionSynchronizationManager}. With the
 * common JDBC auto-configuration, PostgreSQL also receives a transaction-local application_name
 * before work starts. Names should be stable identifiers (at most 63 UTF-8 bytes for PostgreSQL),
 * such as {@code "debcred:import:save-entries"}. REQUIRED joining an existing transaction keeps
 * its owner's label; REQUIRES_NEW labels its own connection. Commit/rollback restores the
 * previous connection label. Non-PostgreSQL databases retain Spring-only naming.
 * Named outsideTransaction calls only carry Spring metadata: no DB transaction is opened or labeled.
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

    /**
     * Runs the work with any current transaction suspended.
     */
    <T> T outsideTransaction(Supplier<T> work);

    void outsideTransaction(Runnable work);

    /**
     * Runs the work with any current transaction suspended.
     */
    <T> T outsideTransaction(String name, Supplier<T> work);

    void outsideTransaction(String name, Runnable work);
}
