package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentOrderOutboxEntity;
import org.springframework.data.r2dbc.repository.*;
import org.springframework.data.repository.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

public interface PaymentOrderOutboxReactiveRepository extends Repository<PaymentOrderOutboxEntity, Long> {
    @Modifying
    @Query("""
            INSERT INTO payment_order_outbox (order_id, topic, event_type, payload)
            VALUES (:orderId, :topic, :eventType, :payload)
            ON CONFLICT (order_id, event_type) DO NOTHING
            """)
    Mono<Void> append(Long orderId, String topic, String eventType, String payload);

    @Query("""
            SELECT id, order_id, event_type, topic, payload FROM payment_order_outbox
            WHERE status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
            ORDER BY created_at, id LIMIT :limit FOR UPDATE SKIP LOCKED
            """)
    Flux<PaymentOrderOutboxEntity> claimPendingBatch(int limit);

    @Modifying
    @Query("""
            UPDATE payment_order_outbox SET attempts = attempts + 1,
            next_attempt_at = CURRENT_TIMESTAMP + make_interval(secs => LEAST(300, power(2, LEAST(attempts, 8)))::int),
            last_error = :error WHERE id = :id
            """)
    Mono<Void> markForRetry(Long id, String error);

    @Modifying
    @Query("""
            UPDATE payment_order_outbox SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP,
            last_error = NULL WHERE id = :id
            """)
    Mono<Void> markPublished(Long id);
}
