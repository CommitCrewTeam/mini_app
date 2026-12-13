package com.miniecommerce.auth.adapter.outbound.persistence.jpa;


import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.LedgerOperationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface LedgerOperationJpaRepository extends JpaRepository<LedgerOperationEntity, String> {
}
