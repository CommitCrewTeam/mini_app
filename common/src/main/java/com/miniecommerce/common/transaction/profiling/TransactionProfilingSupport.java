package com.miniecommerce.common.transaction.profiling;

import jakarta.persistence.EntityManager;
import org.hibernate.Session;

/**
 * PostgreSQL profiling helpers for an existing Hibernate/JPA transaction.
 */
public final class TransactionProfilingSupport {

    private TransactionProfilingSupport() {
    }

    /**
     * Holds the current transaction open for inspection; non-positive seconds disable the hook.
     * Call inside the transaction to inspect. This does not flush pending JPA writes or commit.
     * PostgreSQL reports the connection as active while executing {@code pg_sleep}.
     */
    public static void holdTransactionOpenForProfiling(EntityManager entityManager, int txHoldSeconds) {
        if (txHoldSeconds <= 0) {
            return;
        }
        entityManager.unwrap(Session.class).doWork(connection -> {
            try (var statement = connection.prepareStatement("SELECT pg_sleep(?)")) {
                statement.setInt(1, txHoldSeconds);
                statement.execute();
            }
        });
    }
}
