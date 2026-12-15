package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.common.anotation.KeyTakeWay;
import com.miniecommerce.common.anotation.KeyTakeWayType;

import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity.PaymentAttemptEntity;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface PaymentAttemptReactiveRepository
        extends Repository<PaymentAttemptEntity, String> {

    @Modifying
    @Query("""
            UPDATE payment_attempt SET status = :next, hold_id = :hold, ledger_txn_id = :txn,
                updated_at = CURRENT_TIMESTAMP, version = version + 1,
                next_check_at = CURRENT_TIMESTAMP + CASE WHEN :next = 'UNKNOWN' THEN INTERVAL '30 seconds' ELSE INTERVAL '1 second' END
            WHERE id = :id AND status = :expected AND version = :expectedVersion
            """)
    @KeyTakeWay(types = {KeyTakeWayType.SEMANTIC_LOCK, KeyTakeWayType.ATOMIC_UPDATE},
            message = "The expected business state gates each saga transition; the version check also prevents concurrent transitions from the same snapshot.")
    Mono<Long> transition(String id, String expected, long expectedVersion, String next, String hold, String txn);

    @Modifying
    @Query(
            """
                    INSERT INTO payment_attempt
                        (id, source_account, amount, currency, status, saga_step_fail)
                    VALUES
                        (:id, :source, :amount, :currency, :status, :sagaStepFail)
                    ON CONFLICT (id) DO NOTHING
                    """)
    Mono<Void> insertIfAbsent(
            @Param("id") String id,
            @Param("source") Long source,
            @Param("amount") long amount,
            @Param("currency") String currency,
            @Param("status") String status,
            @Param("sagaStepFail") String[] sagaStepFail);

    Mono<PaymentAttemptEntity> findById(String id);

    @Query(
            """
                    SELECT * FROM payment_attempt
                    WHERE status NOT IN ('SUCCEEDED', 'REVERSED', 'REFUNDED', 'FAILED')
                      AND next_check_at <= CURRENT_TIMESTAMP
                    ORDER BY updated_at LIMIT 50
                    """)
    Flux<PaymentAttemptEntity> findUnfinished();

    @Modifying
    @Query(
            """
                    UPDATE payment_attempt
                    SET updated_at = CURRENT_TIMESTAMP, next_check_at = CURRENT_TIMESTAMP + INTERVAL '5 seconds'
                    WHERE id = :id
                    """)
    Mono<Void> markForRetry(@Param("id") String id);
}
