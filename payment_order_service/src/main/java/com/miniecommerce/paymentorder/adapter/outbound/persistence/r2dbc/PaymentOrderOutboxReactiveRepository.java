package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentOrderOutboxEntity;
import org.springframework.data.r2dbc.repository.*;
import org.springframework.data.repository.Repository;
import reactor.core.publisher.Mono;
public interface PaymentOrderOutboxReactiveRepository extends Repository<PaymentOrderOutboxEntity, String> {
  @Modifying
  @Query("""
      INSERT INTO payment_order_outbox (id, aggregate_id, aggregate_type, topic, message_key, event_type, payload)
      VALUES (:id, :orderId, 'PaymentOrder', :topic, :orderId, :eventType, :payload)
      ON CONFLICT (aggregate_id, event_type) DO NOTHING
      """)
  Mono<Void> append(String id, String orderId, String topic, String eventType, String payload);

  @Query("""
      SELECT id, aggregate_id, aggregate_type, message_key, event_type, topic, payload FROM payment_order_outbox
      WHERE status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
      ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
      """)
  Mono<PaymentOrderOutboxEntity> lockNextPending();

  @Modifying
  @Query("""
      UPDATE payment_order_outbox SET attempts = attempts + 1,
      next_attempt_at = CURRENT_TIMESTAMP + make_interval(secs => LEAST(300, power(2, LEAST(attempts, 8)))::int),
      last_error = :error WHERE id = :id
      """)
  Mono<Void> markForRetry(String id, String error);

  @Modifying
  @Query("""
      UPDATE payment_order_outbox SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP,
      last_error = NULL WHERE id = :id
      """)
  Mono<Void> markPublished(String id);
}
