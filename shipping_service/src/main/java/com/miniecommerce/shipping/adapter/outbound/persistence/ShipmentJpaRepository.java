package com.miniecommerce.shipping.adapter.outbound.persistence;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ShipmentJpaRepository extends JpaRepository<ShipmentEntity, Long> {

    Optional<ShipmentEntity> findFirstByOrderIdOrderByIdAsc(Long orderId);

    List<ShipmentEntity> findAllByOrderIdOrderByIdAsc(Long orderId);
}
