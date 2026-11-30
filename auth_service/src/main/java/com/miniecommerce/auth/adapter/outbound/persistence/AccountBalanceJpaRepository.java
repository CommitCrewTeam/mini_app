package com.miniecommerce.auth.adapter.outbound.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AccountBalanceJpaRepository extends JpaRepository<AccountBalanceEntity, UUID> {}
