package com.miniecommerce.auth.adapter.outbound.persistence.auth;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AuthJpaRepository extends JpaRepository<AuthEntity, UUID> {
  boolean existsByUsername(String username);

  @EntityGraph(attributePaths = {"roles", "roles.permissions"})
  Optional<AuthEntity> findByUsername(String username);

  @Override
  @EntityGraph(attributePaths = {"roles", "roles.permissions"})
  Optional<AuthEntity> findById(UUID id);

  @Override
  @EntityGraph(attributePaths = {"roles", "roles.permissions"})
  List<AuthEntity> findAll();
}
