package com.miniecommerce.common.transaction;

import java.util.Objects;
import java.util.function.Supplier;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

public final class SpringTransactionRunner implements TransactionRunner {

    private final TransactionTemplate required;
    private final TransactionTemplate requiresNew;
    private final TransactionTemplate readOnly;
    private final TransactionTemplate outsideTransaction;

    public SpringTransactionRunner(PlatformTransactionManager transactionManager) {
        this.required = template(transactionManager, TransactionDefinition.PROPAGATION_REQUIRED, false);
        this.requiresNew = template(transactionManager, TransactionDefinition.PROPAGATION_REQUIRES_NEW, false);
        this.readOnly = template(transactionManager, TransactionDefinition.PROPAGATION_REQUIRED, true);
        this.outsideTransaction =
                template(transactionManager, TransactionDefinition.PROPAGATION_NOT_SUPPORTED, false);
    }

    private static TransactionTemplate template(PlatformTransactionManager transactionManager,
            int propagation, boolean readOnly) {
        var template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(propagation);
        template.setReadOnly(readOnly);
        return template;
    }

    /** Copies the shared template and tags the copy, so concurrent threads never race on a name. */
    private static TransactionTemplate named(TransactionTemplate template, String name) {
        var named = new TransactionTemplate(
                Objects.requireNonNull(template.getTransactionManager(), "transaction manager"));
        named.setPropagationBehavior(template.getPropagationBehavior());
        named.setIsolationLevel(template.getIsolationLevel());
        named.setTimeout(template.getTimeout());
        named.setReadOnly(template.isReadOnly());
        named.setName(name);
        return named;
    }

    @Override
    public <T> T required(Supplier<T> work) {
        return required.execute(status -> work.get());
    }

    @Override
    public void required(Runnable work) {
        required.executeWithoutResult(status -> work.run());
    }

    @Override
    public <T> T required(String name, Supplier<T> work) {
        return named(required, name).execute(status -> work.get());
    }

    @Override
    public void required(String name, Runnable work) {
        named(required, name).executeWithoutResult(status -> work.run());
    }

    @Override
    public <T> T requiresNew(Supplier<T> work) {
        return requiresNew.execute(status -> work.get());
    }

    @Override
    public void requiresNew(Runnable work) {
        requiresNew.executeWithoutResult(status -> work.run());
    }

    @Override
    public <T> T requiresNew(String name, Supplier<T> work) {
        return named(requiresNew, name).execute(status -> work.get());
    }

    @Override
    public void requiresNew(String name, Runnable work) {
        named(requiresNew, name).executeWithoutResult(status -> work.run());
    }

    @Override
    public <T> T readOnly(Supplier<T> work) {
        return readOnly.execute(status -> work.get());
    }

    @Override
    public <T> T readOnly(String name, Supplier<T> work) {
        return named(readOnly, name).execute(status -> work.get());
    }

    @Override
    public <T> T outsideTransaction(Supplier<T> work) {
        return outsideTransaction.execute(status -> work.get());
    }

    @Override
    public void outsideTransaction(Runnable work) {
        outsideTransaction.executeWithoutResult(status -> work.run());
    }

    @Override
    public <T> T outsideTransaction(String name, Supplier<T> work) {
        return named(outsideTransaction, name).execute(status -> work.get());
    }

    @Override
    public void outsideTransaction(String name, Runnable work) {
        named(outsideTransaction, name).executeWithoutResult(status -> work.run());
    }
}
