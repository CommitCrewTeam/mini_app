package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.entity.BalanceUpdateImportJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

public interface BalanceUpdateImportJpaRepository
        extends JpaRepository<BalanceUpdateImportJpaEntity, Long>,
        JpaSpecificationExecutor<BalanceUpdateImportJpaEntity> {
}
