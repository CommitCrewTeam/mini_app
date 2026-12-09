package com.miniecommerce.order.adapter.outbound.persistence.jpa;

import com.miniecommerce.order.adapter.outbound.persistence.jpa.entity.OrderOutboxJpaEntity;
import org.springframework.data.jpa.repository.JpaRepository;

public interface OrderOutboxJpaRepository extends JpaRepository<OrderOutboxJpaEntity, String> {
}
