package com.miniecommerce.common.transaction;

/**
 * Applies a diagnostic label to the resource of a newly started transaction.
 */
@FunctionalInterface
public interface TransactionNameBinder {
    void bind(String name);
}
