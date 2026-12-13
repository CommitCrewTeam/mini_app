package com.miniecommerce.auth.adapter.outbound.persistence.jpa;


import com.miniecommerce.auth.adapter.outbound.persistence.jpa.entity.ledger.AccountInboxEntity;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AccountInboxJpaRepository extends JpaRepository<AccountInboxEntity, String> {

    @Modifying
    @Query(value = """
            INSERT INTO account_inbox (message_id, operation_key, fingerprint)
            VALUES (:messageId, :operationKey, :fingerprint)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("messageId") String messageId,
                       @Param("operationKey") String operationKey,
                       @Param("fingerprint") String fingerprint);

    @Query(value = """
            SELECT fingerprint FROM account_inbox WHERE message_id = :messageId OR operation_key = :operationKey
            """, nativeQuery = true)
    List<String> findFingerprints(@Param("messageId") String messageId,
                                  @Param("operationKey") String operationKey);

    Optional<AccountInboxEntity> findByOperationKey(String operationKey);

    @Modifying
    @Query(value = """
            UPDATE account_inbox SET response = :response WHERE operation_key = :operationKey
            """, nativeQuery = true)
    int updateResponse(@Param("operationKey") String operationKey, @Param("response") String response);
}
