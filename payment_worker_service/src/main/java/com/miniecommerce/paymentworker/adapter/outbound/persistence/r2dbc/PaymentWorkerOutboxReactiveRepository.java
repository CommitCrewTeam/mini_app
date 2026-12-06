package com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc;
import com.miniecommerce.paymentworker.adapter.outbound.persistence.r2dbc.entity.PaymentWorkerOutboxEntity;
import org.springframework.data.r2dbc.repository.*;
import org.springframework.data.repository.Repository;
import reactor.core.publisher.Mono;
public interface PaymentWorkerOutboxReactiveRepository extends Repository<PaymentWorkerOutboxEntity, String> {
  @Modifying
  @Query("""
      INSERT INTO payment_worker_outbox (id, aggregate_id, aggregate_type, topic, message_key, event_type, payload, saga_version)
      VALUES (:id, :orderId, 'PaymentWorker', :topic, :orderId, :eventType, :payload, :sagaVersion)
      ON CONFLICT (aggregate_id, saga_version) DO NOTHING
      """)
  Mono<Void> append(String id, String orderId, String topic, String eventType, String payload, long sagaVersion);

  @Query("""
      SELECT id, aggregate_id, aggregate_type, message_key, event_type, topic, payload FROM payment_worker_outbox current_row
      WHERE status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
        AND NOT EXISTS (SELECT 1 FROM payment_worker_outbox earlier
          WHERE earlier.aggregate_id = current_row.aggregate_id
            AND earlier.status = 'PENDING' AND earlier.saga_version < current_row.saga_version)
      ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
      """)
  Mono<PaymentWorkerOutboxEntity> lockNextPending();

  @Modifying
  @Query("""
      UPDATE payment_worker_outbox SET attempts = attempts + 1,
      next_attempt_at = CURRENT_TIMESTAMP + make_interval(secs => LEAST(300, power(2, LEAST(attempts, 8)))::int),
      last_error = :error WHERE id = :id
      """)
  Mono<Void> markForRetry(String id, String error);

  @Modifying
  @Query("""
      UPDATE payment_worker_outbox SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP,
      last_error = NULL WHERE id = :id
      """)
  Mono<Void> markPublished(String id);
}
