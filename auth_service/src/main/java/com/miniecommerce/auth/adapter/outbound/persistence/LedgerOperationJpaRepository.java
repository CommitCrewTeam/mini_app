package com.miniecommerce.auth.adapter.outbound.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerOperationJpaRepository extends JpaRepository<LedgerOperationEntity, String> {}
