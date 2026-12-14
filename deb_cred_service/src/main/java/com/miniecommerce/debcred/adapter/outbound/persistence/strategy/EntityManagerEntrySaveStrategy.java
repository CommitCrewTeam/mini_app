package com.miniecommerce.debcred.adapter.outbound.persistence.strategy;

import jakarta.persistence.EntityManager;

import java.util.List;
import java.util.function.BiFunction;

/**
 * Persists through the JPA session directly; must run inside an open transaction.
 */
public final class EntityManagerEntrySaveStrategy<P, DATA> implements EntrySaveStrategy<P, DATA> {

    private final EntityManager entityManager;
    private final BiFunction<P, DATA, Object> toEntity;

    public EntityManagerEntrySaveStrategy(EntityManager entityManager, BiFunction<P, DATA, Object> toEntity) {
        this.entityManager = entityManager;
        this.toEntity = toEntity;
    }

    @Override
    public void save(P param, List<? extends DATA> data) {
        data.forEach(row -> entityManager.persist(toEntity.apply(param, row)));
    }
}
