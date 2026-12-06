package com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc;
import com.miniecommerce.paymentorder.adapter.outbound.persistence.r2dbc.entity.PaymentOrderEntity;
import java.util.UUID;
import org.springframework.data.r2dbc.repository.*;
import org.springframework.data.repository.Repository;
import reactor.core.publisher.*;
public interface PaymentOrderReactiveRepository extends Repository<PaymentOrderEntity, String> {
  // API state is monotonic: UNKNOWN is retained until a terminal result arrives.
  // Version gating and state validation are atomic, including concurrent consumers.
  @Modifying
  @Query("""
      UPDATE payment_order
      SET status = CASE WHEN status = 'UNKNOWN' AND :newStatus = 'PROCESSING' THEN 'UNKNOWN' ELSE :newStatus END,
          saga_version = :version, saga_state = :sagaState,
          hold_id = :hold, ledger_txn_id = :txn, updated_at = CURRENT_TIMESTAMP
      WHERE id = :id AND saga_version < :version
        AND status IN ('PENDING','PROCESSING','UNKNOWN')
        AND :newStatus IN ('PROCESSING','UNKNOWN','SUCCEEDED','FAILED')
      """)
  Mono<Void> applyWorkerStatus(String id, long version, String sagaState, String newStatus, String hold, String txn);

  @Modifying
  @Query("""
      INSERT INTO payment_order (id,source_account,amount,currency,status)
      VALUES (:id,:source,:amount,:currency,:status) ON CONFLICT (id) DO NOTHING
      """)
  Mono<Void> createIfAbsent(String id, UUID source, long amount, String currency, String status);
  Mono<PaymentOrderEntity> findById(String id);

  @Query("""
      SELECT * FROM payment_order WHERE status NOT IN ('SUCCEEDED','FAILED')
      ORDER BY updated_at LIMIT 50
      """)
  Flux<PaymentOrderEntity> findPending();

  @Modifying
  @Query("""
      UPDATE payment_order SET status=:status,hold_id=:hold,ledger_txn_id=:txn,updated_at=CURRENT_TIMESTAMP
      WHERE id=:id AND status NOT IN ('SUCCEEDED','FAILED')
      """)
  Mono<Void> updatePaymentState(String id, String status, String hold, String txn);

  @Modifying
  @Query("UPDATE payment_order SET updated_at=CURRENT_TIMESTAMP WHERE id=:id")
  Mono<Void> markForRetry(String id);
}
