package com.miniecommerce.auth.adapter.outbound.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerTransactionJpaRepository
    extends JpaRepository<LedgerTransactionEntity, UUID> {

  List<LedgerTransactionEntity> findByAccountIdOrderByCreatedAtDesc(UUID accountId);
}
