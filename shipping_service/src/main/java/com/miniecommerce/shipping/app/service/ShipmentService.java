package com.miniecommerce.shipping.app.service;

import com.miniecommerce.shipping.adapter.outbound.persistence.ShipmentEntity;
import com.miniecommerce.shipping.adapter.outbound.persistence.ShipmentJpaRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Service
public class ShipmentService {

    private final ShipmentJpaRepository shipmentJpaRepository;

    public ShipmentService(ShipmentJpaRepository shipmentJpaRepository) {
        this.shipmentJpaRepository = shipmentJpaRepository;
    }

    @Transactional(readOnly = true)
    public Optional<ShipmentEntity> getById(Long id) {
        return shipmentJpaRepository.findById(id);
    }

    @Transactional(readOnly = true)
    public List<ShipmentEntity> findByOrderId(Long orderId) {
        // simple filter in memory if no query method; better add method, but keep simple
        return shipmentJpaRepository.findAll().stream()
                .filter(s -> s.orderId != null && s.orderId.equals(orderId))
                .toList();
    }
}
