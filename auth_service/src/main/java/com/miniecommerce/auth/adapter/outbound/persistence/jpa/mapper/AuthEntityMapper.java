package com.miniecommerce.auth.adapter.outbound.persistence.jpa.mapper;

import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.auth.AuthEntity;
import com.miniecommerce.auth.domain.Auth;

import java.util.stream.Collectors;

import org.mapstruct.InjectionStrategy;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * Translates between the domain model and the JPA persistence model so that the domain stays
 * free of JPA concerns. The toDomain side keeps hand-written logic because role and permission
 * codes are filtered from the entity's many-to-many collections.
 */
@Mapper(componentModel = "spring", injectionStrategy = InjectionStrategy.CONSTRUCTOR)
public interface AuthEntityMapper {

    default Auth toDomain(AuthEntity entity) {
        if (entity == null) {
            return null;
        }
        return new Auth(
                entity.getId(),
                entity.getUsername(),
                entity.getPasswordHash(),
                entity.isActive(),
                entity.getRoles().stream()
                        .filter(role -> role.isActive())
                        .map(role -> role.getCode())
                        .collect(Collectors.toUnmodifiableSet()),
                entity.getRoles().stream()
                        .filter(role -> role.isActive())
                        .flatMap(role -> role.getPermissions().stream())
                        .filter(permission -> permission.isActive())
                        .map(permission -> permission.getCode())
                        .collect(Collectors.toUnmodifiableSet()));
    }

    /**
     * Roles are managed through the role-assignment port, never through the auth aggregate.
     */
    @Mapping(target = "id", source = "id")
    @Mapping(target = "username", source = "username")
    @Mapping(target = "passwordHash", source = "passwordHash")
    @Mapping(target = "active", source = "active")
    @Mapping(target = "createdAt", ignore = true)
    @Mapping(target = "updatedAt", ignore = true)
    @Mapping(target = "roles", ignore = true)
    AuthEntity toEntity(Auth auth);
}
