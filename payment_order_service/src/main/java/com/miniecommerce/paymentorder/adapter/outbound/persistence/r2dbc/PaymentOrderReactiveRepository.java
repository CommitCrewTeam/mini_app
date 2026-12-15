package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentOrderEntity;
import org.springframework.data.r2dbc.repository.*;
import org.springframework.data.repository.Repository;
import reactor.core.publisher.*;

public interface PaymentOrderReactiveRepository extends Repository<PaymentOrderEntity, Long> {
    // Version gating and state validation are atomic, including concurrent consumers.
    // :newStatus is payment_order's own state, derived from the worker reply before this call.
    @Modifying
    @Query("""
            UPDATE payment_order
            SET status = :newStatus,
                payment_worker_saga_version = :paymentWorkerSagaVersion,
                payment_worker_saga_state = :paymentWorkerSagaState,
                hold_id = :hold, ledger_txn_id = :txn, updated_at = CURRENT_TIMESTAMP
            WHERE id = :id AND payment_worker_saga_version < :paymentWorkerSagaVersion
              AND status IN ('PENDING','PROCESSING')
              AND :newStatus IN ('PROCESSING','SUCCEEDED','FAILED')
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "Only open PENDING/PROCESSING payments accept worker progress; terminal states stay closed, while the version guard rejects older replies.")
    Mono<Long> applyWorkerStatus(Long id, long paymentWorkerSagaVersion,
                                 String paymentWorkerSagaState, String newStatus, String hold, String txn);

    @Modifying
    @Query("""
            INSERT INTO payment_order (id,source_account_id,amount,currency,status,saga_step_fail)
            VALUES (:id,:source,:amount,:currency,:status,:sagaStepFail) ON CONFLICT (id) DO NOTHING
            """)
    Mono<Void> createIfAbsent(Long id, Long source, long amount, String currency, String status, String[] sagaStepFail);

    Mono<PaymentOrderEntity> findById(Long id);
}
