package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;
import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderOutboxEntity;
import org.springframework.data.r2dbc.repository.*;
import org.springframework.data.repository.Repository;
import reactor.core.publisher.Mono;
public interface OrderOutboxReactiveRepository extends Repository<OrderOutboxEntity, String> {
  /**
   * One outbox row per aggregate and event type: a re-run of the same step reuses the same
   * deterministic id and is dropped here, so no duplicate message is ever published. The order
   * saga sends several different messages per order (payment command, then shipment command).
   */
  @Modifying
  @Query("""
      INSERT INTO order_outbox (id, aggregate_id, aggregate_type, topic, message_key, event_type, payload)
      VALUES (:id, :orderId, 'Order', :topic, :orderId, :eventType, :payload)
      ON CONFLICT (aggregate_id, event_type) DO NOTHING
      """)
  Mono<Void> append(String id, String orderId, String topic, String eventType, String payload);

  @Query("""
      SELECT id, aggregate_id, aggregate_type, message_key, event_type, topic, payload FROM order_outbox
      WHERE status = 'PENDING' AND next_attempt_at <= CURRENT_TIMESTAMP
      ORDER BY created_at, id LIMIT 1 FOR UPDATE SKIP LOCKED
      """)
  Mono<OrderOutboxEntity> lockNextPending();

  @Modifying
  @Query("""
      UPDATE order_outbox SET attempts = attempts + 1,
      next_attempt_at = CURRENT_TIMESTAMP + make_interval(secs => LEAST(300, power(2, LEAST(attempts, 8)))::int),
      last_error = :error WHERE id = :id
      """)
  Mono<Void> markForRetry(String id, String error);

  @Modifying
  @Query("""
      UPDATE order_outbox SET status = 'PUBLISHED', published_at = CURRENT_TIMESTAMP,
      last_error = NULL WHERE id = :id
      """)
  Mono<Void> markPublished(String id);
}
