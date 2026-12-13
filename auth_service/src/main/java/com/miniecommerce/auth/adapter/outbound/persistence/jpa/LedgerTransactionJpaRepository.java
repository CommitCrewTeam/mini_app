package com.miniecommerce.auth.adapter.outbound.persistence.jpa;


import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.LedgerTransactionEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerTransactionJpaRepository extends JpaRepository<LedgerTransactionEntity, Long> {
}
