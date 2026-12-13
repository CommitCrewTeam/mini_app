package com.miniecommerce.debcred.adapter.outbound.persistence.jpa;

import com.miniecommerce.debcred.adapter.outbound.persistence.jpa.entity.BalanceUpdateImportJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface BalanceUpdateImportJpaRepository
        extends JpaRepository<BalanceUpdateImportJpaEntity, Long>,
        JpaSpecificationExecutor<BalanceUpdateImportJpaEntity> {


}
