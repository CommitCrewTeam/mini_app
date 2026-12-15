package com.miniecommerce.transaction.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import com.miniecommerce.transaction.adapter.outbound.persistence.r2dbc.entity.PaymentTransactionEntity;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Mono;

public interface PaymentTransactionReactiveRepository
        extends Repository<PaymentTransactionEntity, String> {

    @Modifying
    @Query(
            """
                    INSERT INTO payment_transaction
                        (id, source_account, settlement_account, amount, currency, status, saga_step_fail)
                    VALUES
                        (:id, :source, :settlement, :amount, :currency, :status, :sagaStepFail)
                    ON CONFLICT (id) DO NOTHING
                    """)
    Mono<Void> insertIfAbsent(
            @Param("id") String id,
            @Param("source") Long source,
            @Param("settlement") Long settlement,
            @Param("amount") long amount,
            @Param("currency") String currency,
            @Param("status") String status,
            @Param("sagaStepFail") String[] sagaStepFail);

    Mono<PaymentTransactionEntity> findById(String id);

    @Modifying
    @Query(
            """
                    UPDATE payment_transaction
                    SET status = :status, hold_id = :hold, ledger_txn_id = :txn,
                        updated_at = CURRENT_TIMESTAMP
                    WHERE id = :id AND (
                        (:status = 'HELD' AND status = 'HOLD_PENDING') OR
                        (:status = 'SUCCEEDED' AND status = 'POST_PENDING') OR
                        (:status = 'FAILED' AND status IN ('HOLD_PENDING', 'RELEASE_PENDING')))
                    """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "A result is accepted only in its matching pending state, preventing a late HOLD/POST/RELEASE reply from overwriting another phase.")
    Mono<Long> updatePaymentState(
            @Param("id") String id,
            @Param("status") String status,
            @Param("hold") String hold,
            @Param("txn") String txn);

    @Modifying
    @Query(
            """
                    UPDATE payment_transaction
                    SET status = :status, updated_at = CURRENT_TIMESTAMP
                    WHERE id = :id AND status = 'HELD'
                    """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "HELD -> POST_PENDING or RELEASE_PENDING persists the settlement intent; conflicting post and release requests cannot both claim the hold.")
    Mono<Long> requestSettlement(@Param("id") String id, @Param("status") String status);

}
