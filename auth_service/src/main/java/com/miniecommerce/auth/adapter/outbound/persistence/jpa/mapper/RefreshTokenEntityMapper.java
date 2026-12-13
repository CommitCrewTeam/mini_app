package com.miniecommerce.auth.adapter.outbound.persistence.jpa.mapper;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.auth.RefreshTokenEntity;
import com.miniecommerce.auth.domain.RefreshToken;
import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;

/**
 * Translates between the domain model and the JPA persistence model so that the domain stays
 * free of JPA concerns.
 */
@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface RefreshTokenEntityMapper {

    RefreshToken toDomain(RefreshTokenEntity entity);

    RefreshTokenEntity toEntity(RefreshToken refreshToken);
}
