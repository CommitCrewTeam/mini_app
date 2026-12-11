package com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa.mapper;

import com.miniecommerce.debcredworker.adapter.outbound.persistence.jpa.entity.AdjustmentAttemptJpaEntity;
import com.miniecommerce.debcredworker.domain.AdjustmentAttempt;
import com.miniecommerce.debcredworker.domain.enums.AdjustmentStatus;
import com.miniecommerce.debcredworker.domain.enums.Direction;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;

@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface AdjustmentAttemptJpaMapper {

    @Mapping(target = "direction", qualifiedByName = "toDirection")
    @Mapping(target = "status", qualifiedByName = "toStatus")
    AdjustmentAttempt toDomain(AdjustmentAttemptJpaEntity entity);

    @Named("toDirection")
    default Direction toDirection(String value) {
        return Direction.from(value);
    }

    @Named("toStatus")
    default AdjustmentStatus toStatus(String value) {
        return AdjustmentStatus.from(value);
    }
}
