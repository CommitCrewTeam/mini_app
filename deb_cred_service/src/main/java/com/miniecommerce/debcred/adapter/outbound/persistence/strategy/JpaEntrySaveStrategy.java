package com.miniecommerce.debcred.adapter.outbound.persistence.strategy;

import java.util.List;
import java.util.function.BiFunction;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Saves through Spring Data's {@code saveAll}; the domain supplies the entity mapping.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public final class JpaEntrySaveStrategy<P, DATA> implements EntrySaveStrategy<P, DATA> {

    private final JpaRepository repository;
    private final BiFunction<P, DATA, Object> toEntity;

    public JpaEntrySaveStrategy(JpaRepository repository, BiFunction<P, DATA, Object> toEntity) {
        this.repository = repository;
        this.toEntity = toEntity;
    }

    @Override
    public void save(P param, List<? extends DATA> data) {
        repository.saveAll(data.stream().map(row -> toEntity.apply(param, row)).toList());
    }
}
