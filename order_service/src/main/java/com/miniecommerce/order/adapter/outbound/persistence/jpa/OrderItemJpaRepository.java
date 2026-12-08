package com.miniecommerce.order.adapter.outbound.persistence.jpa;

import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderItemJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderItemJpaRepository extends JpaRepository<OrderItemJpaEntity, Long> {
}
