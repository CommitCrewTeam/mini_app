package com.miniecommerce.shipping.adapter.outbound.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ShipmentJpaRepository extends JpaRepository<ShipmentEntity, Long> {
}
