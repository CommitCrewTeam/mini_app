package com.miniecommerce.order.adapter.outbound.persistence.r2dbc;

import com.miniecommerce.order.adapter.outbound.persistence.r2dbc.entity.OrderEntity;
import org.springframework.data.r2dbc.repository.Modifying;
import org.springframework.data.r2dbc.repository.Query;
import org.springframework.data.repository.Repository;
import reactor.core.publisher.Mono;

public interface OrderReactiveRepository extends Repository<OrderEntity, Long> {
  Mono<OrderEntity> findById(Long id);

  // Return the database-generated ID before publishing events or saving items.
  @Query("""
      INSERT INTO orders (customer_id, status, shipping_fee, total_amount, created_at, updated_at)
      VALUES (:#{[0].customerId}, :#{[0].status}, :#{[0].shippingFee},
              :#{[0].totalAmount}, :#{[0].createdAt}, :#{[0].updatedAt})
      RETURNING *
      """)
  Mono<OrderEntity> insert(OrderEntity order);
  @Modifying
  @Query("""
      UPDATE orders SET status=:status,updated_at=CURRENT_TIMESTAMP
      WHERE id=:id AND status IN (:previousStatuses)
      """)
  Mono<Long> updateStatusIfIn(Long id, String status, java.util.List<String> previousStatuses);
}
