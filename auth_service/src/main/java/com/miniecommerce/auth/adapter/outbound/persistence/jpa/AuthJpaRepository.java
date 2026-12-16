package com.miniecommerce.auth.adapter.outbound.persistence.jpa;


import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.auth.AuthEntity;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthJpaRepository extends JpaRepository<AuthEntity, Long> {

    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    Optional<AuthEntity> findByUsername(String username);

    @Override
    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    Optional<AuthEntity> findById(Long id);

    @Override
    @EntityGraph(attributePaths = {"roles", "roles.permissions"})
    List<AuthEntity> findAll();

    /**
     * Inserts the account and its zero-balance row in one statement; the unique constraint on
     * username rejects duplicates without a separate existence query.
     */
    @Query(value = """
            WITH new_account AS (
                INSERT INTO auth_accounts (username, password_hash, active, created_at, updated_at)
                VALUES (:username, :passwordHash, :active, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
                RETURNING id, username, password_hash, active
            ),
            new_balance AS (
                INSERT INTO account_balance (account_id, currency, balance, held_amount, version, updated_at)
                SELECT id, :currency, 0, 0, 0, CURRENT_TIMESTAMP FROM new_account
            )
            SELECT id, username, password_hash, active FROM new_account
            """, nativeQuery = true)
    List<Object[]> insertAccountWithBalance(@Param("username") String username,
                                            @Param("passwordHash") String passwordHash,
                                            @Param("active") boolean active,
                                            @Param("currency") String currency);
}
