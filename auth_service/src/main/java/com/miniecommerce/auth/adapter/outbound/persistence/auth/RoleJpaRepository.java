package com.miniecommerce.auth.adapter.outbound.persistence.auth;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleJpaRepository extends JpaRepository<RoleEntity, Long> {

  Optional<RoleEntity> findByCode(String code);
}
