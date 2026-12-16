package com.miniecommerce.auth.app.port.outbound.persistence;

import java.util.List;
import java.util.Optional;

import com.miniecommerce.auth.domain.Auth;

public interface AuthRepositoryPort {
    boolean existsByUsername(String username);

    Optional<Auth> findByUsername(String username);

    Auth save(Auth auth);

    Optional<Auth> findById(Long id);

    List<Auth> findAll();
}
